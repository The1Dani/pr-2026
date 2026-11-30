package org.example;

import java.net.InetAddress;

public class Peer {
    /** Value of {@link #unicastPort()} while we have not yet received a HELLO from this peer. */
    public static final int UNKNOWN_PORT = -1;

    private final String sessionId;
    private final String username;
    private InetAddress address;
    private int unicastPort = UNKNOWN_PORT;
    private long lastSeen;
    private boolean active;

    public Peer(String sessionId, String username, InetAddress address, long lastSeen) {
        this.sessionId = sessionId;
        this.username = username;
        this.address = address;
        this.lastSeen = lastSeen;
        this.active = true;
    }

    public String sessionId() { return sessionId; }
    public String username() { return username; }
    public InetAddress address() { return address; }
    public int unicastPort() { return unicastPort; }
    public boolean hasUnicastPort() { return unicastPort != UNKNOWN_PORT; }
    public long lastSeen() { return lastSeen; }
    public boolean isActive() { return active; }

    /**
     * Refreshes the IP and last-seen time. The port is left alone: heartbeats and messages come
     * from the shared broadcast port, not from the peer's unicast port.
     */
    void seen(InetAddress address, long now) {
        this.address = address;
        this.lastSeen = now;
    }

    /** Set from the source port of a HELLO, which is always sent from the peer's unicast socket. */
    void setUnicastPort(int unicastPort) {
        this.unicastPort = unicastPort;
    }

    void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public String toString() {
        String port = hasUnicastPort() ? String.valueOf(unicastPort) : "?";
        return username + " (" + address.getHostAddress() + ":" + port + ")";
    }
}
