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

    /**
     * Called for every HELLO. HELLO is always sent from the peer's unicast socket, so
     * {@code unicastPort} (the datagram's source port) is where we reach them for private messages.
     *
     * @param announcement true for a broadcast HELLO (the user just joined), false for a unicast
     *                     HELLO reply (the user was already online before us)
     * @return the registered peer
     */
    public synchronized Peer onHello(String sessionId, String username, InetAddress address, int unicastPort,
                                     long now, boolean announcement) {
        Peer peer = peers.get(sessionId);
        if (peer == null) {
            peer = new Peer(sessionId, username, address, now);
            peer.setUnicastPort(unicastPort);
            peers.put(sessionId, peer);
            System.out.println("* " + peer + (announcement ? " joined and says hello to everyone" : " is online"));
            return peer;
        }
        peer.setUnicastPort(unicastPort);
        markSeen(peer, address, now);
        return peer;
    }

    /**
     * Called for every HEARTBEAT received from another user. An unknown session id here is a user
     * who was already online before we started (or whose HELLO was lost), so they did not just join.
     *
     * @return true if we still don't know this peer's unicast port (its HELLO never reached us)
     */
    public synchronized boolean onHeartbeat(String sessionId, String username, InetAddress address, long now) {
        Peer peer = peers.get(sessionId);
        if (peer == null) {
            peer = new Peer(sessionId, username, address, now);
            peers.put(sessionId, peer);
            System.out.println("* " + peer + " is online");
            return true;
        }
        markSeen(peer, address, now);
        return !peer.hasUnicastPort();
    }

    private void markSeen(Peer peer, InetAddress address, long now) {
        peer.seen(address, now);
        if (!peer.isActive()) {
            peer.setActive(true);
            System.out.println("* " + peer + " is active again");
        }
    }

    /**
     * Called when a user sends BYE: removes them immediately instead of waiting for the timeout.
     * BYE comes from the peer's unicast socket; if we know that port and the BYE came from another
     * one, it isn't from that client and is ignored.
     */
    public synchronized void onBye(String sessionId, int sourcePort) {
        Peer peer = peers.get(sessionId);
        if (peer == null || (peer.hasUnicastPort() && peer.unicastPort() != sourcePort)) {
            return;
        }
        peers.remove(sessionId);
        System.out.println("* " + peer + " left");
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
