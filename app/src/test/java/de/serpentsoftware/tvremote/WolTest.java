package de.serpentsoftware.tvremote;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class WolTest {
    @Test
    public void normalizesCommonSpellings() {
        assertEquals("12:34:56:ab:cd:ef", Wol.normalize("12:34:56:AB:CD:EF"));
        assertEquals("12:34:56:ab:cd:ef", Wol.normalize("12-34-56-ab-cd-ef"));
        assertEquals("12:34:56:ab:cd:ef", Wol.normalize("12:34:56:abcd:EF"));
        assertEquals("12:34:56:ab:cd:ef", Wol.normalize("123456abcdef"));
        assertNull(Wol.normalize("12:34:56:ab:cd"));
        assertNull(Wol.normalize("zz:34:56:ab:cd:ef"));
        assertNull(Wol.normalize(""));
    }

    @Test
    public void packetIsSixFfThenSixteenMacs() {
        byte[] p = Wol.packet("01:02:03:04:05:06");
        assertEquals(102, p.length);
        for (int i = 0; i < 6; i++) assertEquals((byte) 0xFF, p[i]);
        for (int r = 0; r < 16; r++) {
            assertArrayEquals(new byte[] {1, 2, 3, 4, 5, 6}, java.util.Arrays.copyOfRange(p, 6 + 6 * r, 12 + 6 * r));
        }
    }

    @Test
    public void subnetBroadcast() {
        assertEquals("192.168.1.255", Wol.subnetBroadcast("192.168.1.50"));
        assertNull(Wol.subnetBroadcast("tv.local"));
    }
}
