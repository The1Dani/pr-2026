package org.example;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Receives presence and chat datagrams and periodically checks for timed-out users. */
public class PresenceListener implements AutoCloseable {
    private final UdpChannel channel;
    private final String ownSessionId;
    private final PeerRegistry registry;
    private final Subnet subnet;
    private final Thread receiver;
    private final ScheduledExecutorService timeoutChecker =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "timeout-check");
                t.setDaemon(true);
                return t;
            });

    public PresenceListener(UdpChannel channel, String ownSessionId, PeerRegistry registry, Subnet subnet) {
        this.channel = channel;
        this.ownSessionId = ownSessionId;
        this.registry = registry;
        this.subnet = subnet;
        this.receiver = new Thread(this::receiveLoop, "receiver");
        this.receiver.setDaemon(true);
    }

    public void start() {
        receiver.start();
        timeoutChecker.scheduleAtFixedRate(
                () -> registry.checkTimeouts(System.currentTimeMillis()),
                Config.TIMEOUT_CHECK_INTERVAL_SECONDS, Config.TIMEOUT_CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void receiveLoop() {
        DatagramSocket socket = channel.socket();
        byte[] buffer = new byte[Config.RECEIVE_BUFFER_SIZE];
        while (!socket.isClosed()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
            } catch (SocketException e) {
                return; // socket closed on shutdown
            } catch (IOException e) {
                System.err.println("Receive failed: " + e.getMessage());
                continue;
            }
            String text = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
            handle(text, packet);
        }
    }

    private void handle(String text, DatagramPacket packet) {
        if (!subnet.contains(packet.getAddress())) {
            return; // only accept traffic from our own subnet
        }
        Packet p;
        try {
            p = Packet.fromJson(text);
        } catch (IllegalArgumentException e) {
            return; // not valid JSON, not one of ours
        }
        if (p.type() == null || p.sessionId() == null || p.username() == null) {
            return; // missing required fields
        }
        if (p.sessionId().equals(ownSessionId)) {
            return; // our own broadcast echoed back
        }
        String from = p.username() + " @ " + packet.getAddress().getHostAddress();
        switch (p.type()) {
            case Packet.HEARTBEAT ->
                    registry.onHeartbeat(p.sessionId(), p.username(), packet.getAddress(),
                            System.currentTimeMillis());
            case Packet.BYE -> registry.onBye(p.sessionId());
            // A new user announced itself: register it right away, without waiting for a heartbeat.
            case Packet.HELLO ->
                    registry.onHello(p.sessionId(), p.username(), packet.getAddress(),
                            System.currentTimeMillis());
            case Packet.MSG -> {
                if (p.text() != null) {
                    System.out.println("[" + from + "] " + p.text());
                }
            }
            case Packet.DIRECT -> {
                // Only show it if it's addressed to us (another client on the same host may receive it).
                if (p.text() != null && ownSessionId.equals(p.to())) {
                    System.out.println("[private from " + from + "] " + p.text());
                }
            }
            default -> { } // unknown type, ignore
        }
    }

    @Override
    public void close() {
        timeoutChecker.shutdownNow();
    }
}
