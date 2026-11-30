package org.example;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Receives datagrams on both sockets and periodically checks for timed-out users.
 * <ul>
 *   <li>broadcast socket: HELLO announcements, HEARTBEAT, MSG, BYE</li>
 *   <li>unicast socket: HELLO replies, DIRECT</li>
 * </ul>
 */
public class PresenceListener implements AutoCloseable {
    private final ChatService chat;
    private final String ownSessionId;
    private final PeerRegistry registry;
    private final Subnet subnet;
    private final MessageCipher cipher;
    private final List<Thread> receivers;
    private final ScheduledExecutorService timeoutChecker =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "timeout-check");
                t.setDaemon(true);
                return t;
            });

    public PresenceListener(UdpChannel channel, ChatService chat, String ownSessionId, PeerRegistry registry,
                            Subnet subnet, MessageCipher cipher) {
        this.chat = chat;
        this.ownSessionId = ownSessionId;
        this.registry = registry;
        this.subnet = subnet;
        this.cipher = cipher;
        this.receivers = List.of(
                receiverThread(channel.broadcastSocket(), false, "broadcast-receiver"),
                receiverThread(channel.unicastSocket(), true, "unicast-receiver"));
    }

    private Thread receiverThread(DatagramSocket socket, boolean unicast, String name) {
        Thread t = new Thread(() -> receiveLoop(socket, unicast), name);
        t.setDaemon(true);
        return t;
    }

    public void start() {
        receivers.forEach(Thread::start);
        timeoutChecker.scheduleAtFixedRate(
                () -> registry.checkTimeouts(System.currentTimeMillis()),
                Config.TIMEOUT_CHECK_INTERVAL_SECONDS, Config.TIMEOUT_CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void receiveLoop(DatagramSocket socket, boolean unicast) {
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
            handle(text, packet, unicast);
        }
    }

    /** @param unicast true if the datagram arrived on our unicast socket, false for the broadcast socket */
    private void handle(String text, DatagramPacket packet, boolean unicast) {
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
        long now = System.currentTimeMillis();
        String from = p.username() + " @ " + packet.getAddress().getHostAddress();
        switch (p.type()) {
            // HELLO always comes from the sender's unicast socket, so its source port is the sender's unicast port.
            case Packet.HELLO -> {
                Peer peer = registry.onHello(p.sessionId(), p.username(), packet.getAddress(), packet.getPort(),
                        now, !unicast);
                if (!unicast) {
                    // A broadcast HELLO: someone joined. Reply by unicast so they learn our port too.
                    // A unicast HELLO is already a reply, so we never answer it (no ping-pong).
                    chat.replyHello(peer);
                }
            }
            case Packet.HEARTBEAT -> {
                if (!unicast && registry.onHeartbeat(p.sessionId(), p.username(), packet.getAddress(), now)) {
                    chat.reannounce(); // we missed this peer's HELLO, so we don't know its unicast port yet
                }
            }
            case Packet.BYE -> {
                if (!unicast) {
                    registry.onBye(p.sessionId(), packet.getPort());
                }
            }
            case Packet.MSG -> {
                if (!unicast && p.text() != null) {
                    System.out.println("[" + from + "] " + p.text());
                }
            }
            case Packet.DIRECT -> {
                // Private messages arrive only on the unicast socket; still check they are addressed to us.
                if (unicast && p.text() != null && ownSessionId.equals(p.to())) {
                    try {
                        String plain = cipher.decrypt(p.text(), p.sessionId(), ownSessionId);
                        System.out.println("[private from " + from + "] " + plain);
                    } catch (MessageCipher.DecryptionException e) {
                        System.out.println("* Private message from " + from + " could not be decrypted: "
                                + e.getMessage());
                    }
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
