package org.example;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Owns the two UDP sockets of a client:
 * <ul>
 *   <li><b>broadcast socket</b>: bound to the shared port with SO_REUSEADDR. Sends HEARTBEAT and MSG
 *       and receives every broadcast (including other users' HELLO and BYE).</li>
 *   <li><b>unicast socket</b>: bound to a free port chosen by the OS, unique to this client. Sends
 *       HELLO and BYE (so peers learn this port from the datagram's source port), HELLO replies and
 *       DIRECT messages, and receives HELLO replies and DIRECT messages.</li>
 * </ul>
 */
public class UdpChannel implements AutoCloseable {
    private final DatagramSocket broadcastSocket;
    private final DatagramSocket unicastSocket;
    private final InetAddress broadcastAddress;
    private final int port;

    public UdpChannel(int port, String broadcastAddress) throws IOException {
        this.port = port;
        this.broadcastAddress = InetAddress.getByName(broadcastAddress);
        // Create unbound so SO_REUSEADDR can be set before bind;
        // this lets several clients share the port on the same machine.
        this.broadcastSocket = new DatagramSocket(null);
        broadcastSocket.setReuseAddress(true);
        broadcastSocket.setBroadcast(true);
        broadcastSocket.bind(new InetSocketAddress(port));
        try {
            // Port 0: the OS picks a free port, so every client gets its own.
            this.unicastSocket = new DatagramSocket(0);
            unicastSocket.setBroadcast(true); // it broadcasts HELLO and BYE
        } catch (IOException e) {
            broadcastSocket.close();
            throw e;
        }
    }

    /** Broadcasts from the shared-port socket (HEARTBEAT, MSG). */
    public void broadcast(String text) throws IOException {
        send(broadcastSocket, text, broadcastAddress, port);
    }

    /**
     * Broadcasts from the unicast socket (HELLO, BYE). Receivers read the datagram's source port
     * and store it as our unicast port.
     */
    public void announce(String text) throws IOException {
        send(unicastSocket, text, broadcastAddress, port);
    }

    /** Sends a datagram directly to one peer's unicast port. */
    public void sendTo(String text, InetAddress address, int peerPort) throws IOException {
        send(unicastSocket, text, address, peerPort);
    }

    private static void send(DatagramSocket socket, String text, InetAddress address, int port) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(data, data.length, address, port));
    }

    public InetAddress broadcastAddress() {
        return broadcastAddress;
    }

    public int unicastPort() {
        return unicastSocket.getLocalPort();
    }

    public DatagramSocket broadcastSocket() {
        return broadcastSocket;
    }

    public DatagramSocket unicastSocket() {
        return unicastSocket;
    }

    @Override
    public void close() {
        broadcastSocket.close();
        unicastSocket.close();
    }
}
