package org.example;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Broadcasts HEARTBEAT (broadcast socket) while running and BYE (unicast socket) once when closed. */
public class HeartbeatService implements AutoCloseable {
    private final UdpChannel channel;
    private final String sessionId;
    private final String username;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "heartbeat");
                t.setDaemon(true);
                return t;
            });

    public HeartbeatService(UdpChannel channel, String sessionId, String username) {
        this.channel = channel;
        this.sessionId = sessionId;
        this.username = username;
    }

    /** Broadcasts HEARTBEAT immediately and then every interval; peers discover us from the first one. */
    public void start() {
        scheduler.scheduleAtFixedRate(this::beat,
                0, Config.HEARTBEAT_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void beat() {
        try {
            channel.broadcast(Packet.heartbeat(sessionId, username).toJson());
        } catch (IOException e) {
            // Don't let one failed send cancel the scheduled task.
            System.err.println("Heartbeat failed: " + e.getMessage());
        }
    }

    /**
     * Stops heartbeats and broadcasts BYE so peers drop us immediately.
     * Safe to call more than once (e.g. from /quit and from the Ctrl+C shutdown hook); BYE is sent only once.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        scheduler.shutdownNow();
        try {
            // From the unicast socket, like HELLO, so peers can match it to the port they stored.
            channel.announce(Packet.bye(sessionId, username).toJson());
        } catch (IOException e) {
            System.err.println("Failed to send BYE: " + e.getMessage());
        }
    }
}
