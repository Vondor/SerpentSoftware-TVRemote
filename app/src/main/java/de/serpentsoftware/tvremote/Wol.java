package de.serpentsoftware.tvremote;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Locale;

/**
 * Wake-on-LAN: wakes a TV in standby that has left the network. The magic packet is six 0xFF bytes and
 * the TV's MAC address sixteen times, sent as a broadcast so it reaches a TV that has no IP address any more.
 */
final class Wol {
    private static final int[] PORTS = {9, 7};

    private Wol() {
    }

    /** "12-34-56:AB:CDEF" and the like to "12:34:56:ab:cd:ef", or null if it is not a MAC address. */
    static String normalize(String mac) {
        if (mac == null) return null;
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "").toLowerCase(Locale.ROOT);
        if (hex.length() != 12 || mac.replaceAll("[0-9A-Fa-f:\\-. ]", "").length() != 0) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i += 2) {
            if (i > 0) b.append(':');
            b.append(hex, i, i + 2);
        }
        return b.toString();
    }

    static byte[] packet(String mac) {
        String hex = normalize(mac);
        if (hex == null) throw new IllegalArgumentException("not a MAC address: " + mac);
        hex = hex.replace(":", "");
        byte[] m = new byte[6];
        for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        byte[] p = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) p[i] = (byte) 0xFF;
        for (int i = 0; i < 16; i++) System.arraycopy(m, 0, p, 6 + 6 * i, 6);
        return p;
    }

    /** The /24 broadcast address next to an IPv4 host ("192.168.1.50" to "192.168.1.255"), or null. */
    static String subnetBroadcast(String host) {
        if (host == null || !host.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")) return null;
        return host.substring(0, host.lastIndexOf('.')) + ".255";
    }

    /** Sends the packet three times to the global and the TV's subnet broadcast, ports 9 and 7. */
    static void send(String mac, String host) throws IOException {
        byte[] p = packet(mac);
        String subnet = subnetBroadcast(host);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            for (int round = 0; round < 3; round++) {
                for (int port : PORTS) {
                    s.send(new DatagramPacket(p, p.length, InetAddress.getByName("255.255.255.255"), port));
                    if (subnet != null) s.send(new DatagramPacket(p, p.length, InetAddress.getByName(subnet), port));
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
