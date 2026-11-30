package org.example;

import java.io.IOException;
import java.util.List;

/** Sends chat messages: to everyone via broadcast, or to one user via unicast. */
public class ChatService {
    private final UdpChannel channel;
    private final PeerRegistry registry;
    private final String sessionId;
    private final String username;

    public ChatService(UdpChannel channel, PeerRegistry registry, String sessionId, String username) {
        this.channel = channel;
        this.registry = registry;
        this.sessionId = sessionId;
        this.username = username;
    }

    /** Broadcasts HELLO to announce that we joined the channel. */
    public void announce() throws IOException {
        channel.broadcast(Packet.hello(sessionId, username).toJson());
    }

    /** Broadcasts a message to all users on the network. */
    public void broadcast(String text) throws IOException {
        channel.broadcast(Packet.broadcast(sessionId, username, text).toJson());
    }

    /**
     * Sends a private message to every active user with the given name.
     *
     * @return the number of peers the message was sent to (0 if the user is unknown or inactive)
     */
    public int sendTo(String targetUsername, String text) throws IOException {
        List<Peer> targets = registry.findActive(targetUsername);
        for (Peer peer : targets) {
            String packet = Packet.direct(sessionId, username, peer.sessionId(), text).toJson();
            channel.sendTo(packet, peer.address());
        }
        return targets.size();
    }
}
