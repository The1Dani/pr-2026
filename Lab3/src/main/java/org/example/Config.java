package org.example;

public final class Config {
    public static final int PORT = 5000;
    public static final String BROADCAST_ADDRESS = "255.255.255.255";
    /** Subnet used when none is passed as a program argument. */
    public static final String DEFAULT_SUBNET = "192.168.1.0/24";
    public static final long HEARTBEAT_INTERVAL_MS = 500;
    public static final long PEER_TIMEOUT_MS = 1500;
    public static final long TIMEOUT_CHECK_INTERVAL_MS = 250;
    public static final int MAX_USERNAME_LENGTH = 20;
    public static final int MAX_MESSAGE_LENGTH = 500;
    public static final int RECEIVE_BUFFER_SIZE = 4096;

    private Config() {
    }
}
