package org.example;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Tracks other users by session id and reports when they become active or inactive. */
public class PeerRegistry {
    private final Map<String, Peer> peers = new HashMap<>();

    /** Called when a user sends HELLO: they have just joined the chat. */
    public synchronized void onHello(String sessionId, String username, InetAddress address, long now) {
        Peer peer = peers.get(sessionId);
        if (peer == null) {
            peer = new Peer(sessionId, username, address, now);
            peers.put(sessionId, peer);
            System.out.println("* " + peer + " joined and says hello to everyone");
            return;
        }
        markSeen(peer, address, now);
    }

    /**
     * Called for every HEARTBEAT received from another user. An unknown session id here is a user
     * who was already online before we started (or whose HELLO was lost), so they did not just join.
     */
    public synchronized void onHeartbeat(String sessionId, String username, InetAddress address, long now) {
        Peer peer = peers.get(sessionId);
        if (peer == null) {
            peer = new Peer(sessionId, username, address, now);
            peers.put(sessionId, peer);
            System.out.println("* " + peer + " is online");
            return;
        }
        markSeen(peer, address, now);
    }

    private void markSeen(Peer peer, InetAddress address, long now) {
        peer.seen(address, now);
        if (!peer.isActive()) {
            peer.setActive(true);
            System.out.println("* " + peer + " is active again");
        }
    }

    /** Called when a user sends BYE: removes them immediately instead of waiting for the timeout. */
    public synchronized void onBye(String sessionId) {
        Peer peer = peers.remove(sessionId);
        if (peer != null) {
            System.out.println("* " + peer + " left");
        }
    }

    /** Marks peers inactive if no heartbeat arrived within the timeout. */
    public synchronized void checkTimeouts(long now) {
        for (Peer peer : peers.values()) {
            if (peer.isActive() && now - peer.lastSeen() > TimeUnit.SECONDS.toMillis(Config.PEER_TIMEOUT_SECONDS)) {
                peer.setActive(false);
                System.out.println("* " + peer + " is now inactive");
            }
        }
    }

    /** Returns all currently active peers with the given username (case-sensitive). */
    public synchronized List<Peer> findActive(String username) {
        List<Peer> result = new ArrayList<>();
        for (Peer peer : peers.values()) {
            if (peer.isActive() && peer.username().equals(username)) {
                result.add(peer);
            }
        }
        return result;
    }

    /** Returns a snapshot of all currently active peers. */
    public synchronized List<Peer> activePeers() {
        List<Peer> result = new ArrayList<>();
        for (Peer peer : peers.values()) {
            if (peer.isActive()) {
                result.add(peer);
            }
        }
        return result;
    }
}
