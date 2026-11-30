package org.example;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class UdpChannel implements AutoCloseable {
    private final DatagramSocket socket;
    private final InetAddress broadcastAddress;
    private final int port;

    public UdpChannel(int port, String broadcastAddress) throws IOException {
        this.port = port;
        this.broadcastAddress = InetAddress.getByName(broadcastAddress);
        // Create unbound so SO_REUSEADDR can be set before bind;
        // this lets several clients share the port on the same machine.
        this.socket = new DatagramSocket(null);
        socket.setReuseAddress(true);
        socket.setBroadcast(true);
        socket.bind(new InetSocketAddress(port));
    }

    public void broadcast(String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(data, data.length, broadcastAddress, port));
    }

    /** Sends a datagram directly to one host (unicast) on the shared port. */
    public void sendTo(String text, InetAddress address) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(data, data.length, address, port));
    }

    public InetAddress broadcastAddress() {
        return broadcastAddress;
    }

    public DatagramSocket socket() {
        return socket;
    }

    @Override
    public void close() {
        socket.close();
    }
}
