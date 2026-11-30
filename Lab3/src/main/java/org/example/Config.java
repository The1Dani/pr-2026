package org.example;

public final class Config {
    public static final int PORT = 5000;
    public static final String BROADCAST_ADDRESS = "255.255.255.255";
    /** Subnet used when none is passed as a program argument. */
    public static final String DEFAULT_SUBNET = "192.168.1.0/24";
    /** A HEARTBEAT is broadcast every this many seconds. */
    public static final long HEARTBEAT_INTERVAL_SECONDS = 5;
    /** A peer is marked inactive after this many heartbeats in a row were not heard. */
    public static final int MISSED_HEARTBEATS_LIMIT = 3;
    /** Seconds without a heartbeat before a peer is marked inactive (3 x 5 s = 15 s). */
    public static final long PEER_TIMEOUT_SECONDS = HEARTBEAT_INTERVAL_SECONDS * MISSED_HEARTBEATS_LIMIT;
    /** How often, in seconds, peers are checked for the timeout. */
    public static final long TIMEOUT_CHECK_INTERVAL_SECONDS = 1;
    public static final int MAX_USERNAME_LENGTH = 20;
    public static final int MAX_MESSAGE_LENGTH = 500;
    public static final int RECEIVE_BUFFER_SIZE = 4096;

    private Config() {
    }
}
