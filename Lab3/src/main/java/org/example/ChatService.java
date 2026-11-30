package org.example;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Sends chat messages: to everyone via broadcast, or to one user via unicast. */
public class ChatService {
    private final UdpChannel channel;
    private final PeerRegistry registry;
    private final String sessionId;
    private final String username;
    private final MessageCipher cipher;
    /** When we last broadcast HELLO, to rate-limit re-announcements. */
    private final AtomicLong lastAnnounce = new AtomicLong();

    public ChatService(UdpChannel channel, PeerRegistry registry, String sessionId, String username,
                       MessageCipher cipher) {
        this.channel = channel;
        this.registry = registry;
        this.sessionId = sessionId;
        this.username = username;
        this.cipher = cipher;
    }

    /**
     * Broadcasts HELLO from our unicast socket: peers learn our unicast port from it and reply with
     * their own HELLO, so we learn theirs.
     */
    public void announce() throws IOException {
        lastAnnounce.set(System.currentTimeMillis());
        channel.announce(Packet.hello(sessionId, username).toJson());
    }

    /**
     * Re-broadcasts HELLO when a peer's unicast port is still unknown (its HELLO or its reply to ours
     * was lost), at most once per heartbeat interval.
     */
    public void reannounce() {
        long now = System.currentTimeMillis();
        long last = lastAnnounce.get();
        if (now - last < TimeUnit.SECONDS.toMillis(Config.HEARTBEAT_INTERVAL_SECONDS)
                || !lastAnnounce.compareAndSet(last, now)) {
            return;
        }
        try {
            channel.announce(Packet.hello(sessionId, username).toJson());
        } catch (IOException e) {
            System.err.println("HELLO failed: " + e.getMessage());
        }
    }

    /** Answers a peer's broadcast HELLO with a unicast HELLO, so it learns our unicast port. */
    public void replyHello(Peer peer) {
        try {
            channel.sendTo(Packet.hello(sessionId, username).toJson(), peer.address(), peer.unicastPort());
        } catch (IOException e) {
            System.err.println("HELLO reply to " + peer.username() + " failed: " + e.getMessage());
        }
    }

    /** Broadcasts a message to all users on the network. */
    public void broadcast(String text) throws IOException {
        channel.broadcast(Packet.broadcast(sessionId, username, text).toJson());
    }

    /**
     * Sends a private message, encrypted with AES-GCM (see {@link MessageCipher}), to every active user with the given name whose unicast port we know.
     *
     * @return what happened, so the caller can tell "not online" from "port not known yet"
     */
    public SendResult sendTo(String targetUsername, String text) throws IOException {
        List<Peer> targets = registry.findActive(targetUsername);
        int sent = 0;
        for (Peer peer : targets) {
            if (!peer.hasUnicastPort()) {
                continue;
            }
            String encrypted = cipher.encrypt(text, sessionId, peer.sessionId());
            String packet = Packet.direct(sessionId, username, peer.sessionId(), encrypted).toJson();
            channel.sendTo(packet, peer.address(), peer.unicastPort());
            sent++;
        }
        if (sent < targets.size()) {
            reannounce(); // ask the unreachable ones for their port
        }
        return new SendResult(targets.size(), sent);
    }

    /**
     * @param online    active users with that name
     * @param delivered how many of them the message was sent to (the rest have no known unicast port)
     */
    public record SendResult(int online, int delivered) {
    }
}
