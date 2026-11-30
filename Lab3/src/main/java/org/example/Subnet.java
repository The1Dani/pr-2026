package org.example;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** An IPv4 subnet in CIDR notation, e.g. 192.168.1.0/24. */
public final class Subnet {
    private final int network;
    private final int mask;
    private final int prefixLength;

    public Subnet(String cidr) throws UnknownHostException {
        String[] parts = cidr.split("/");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Expected CIDR like 192.168.1.0/24, got: " + cidr);
        }
        this.prefixLength = Integer.parseInt(parts[1]);
        if (prefixLength < 0 || prefixLength > 32) {
            throw new IllegalArgumentException("Invalid prefix length: " + prefixLength);
        }
        this.mask = prefixLength == 0 ? 0 : -1 << (32 - prefixLength);
        this.network = toInt(InetAddress.getByName(parts[0])) & mask;
    }

    /** True if the address belongs to this subnet. */
    public boolean contains(InetAddress address) {
        return address instanceof Inet4Address && (toInt(address) & mask) == network;
    }

    private static int toInt(InetAddress address) {
        if (!(address instanceof Inet4Address)) {
            throw new IllegalArgumentException("Not an IPv4 address: " + address);
        }
        byte[] b = address.getAddress();
        return (b[0] & 0xFF) << 24 | (b[1] & 0xFF) << 16 | (b[2] & 0xFF) << 8 | (b[3] & 0xFF);
    }

    private static InetAddress toAddress(int value) throws UnknownHostException {
        return InetAddress.getByAddress(new byte[]{
                (byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value});
    }

    @Override
    public String toString() {
        try {
            return toAddress(network).getHostAddress() + "/" + prefixLength;
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }
}
