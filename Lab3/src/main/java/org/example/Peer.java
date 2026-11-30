package org.example;

import java.net.InetAddress;

public class Peer {
    private final String sessionId;
    private final String username;
    private InetAddress address;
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
    public long lastSeen() { return lastSeen; }
    public boolean isActive() { return active; }

    void seen(InetAddress address, long now) {
        this.address = address;
        this.lastSeen = now;
    }

    void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public String toString() {
        return username + " (" + address.getHostAddress() + ")";
    }
}
