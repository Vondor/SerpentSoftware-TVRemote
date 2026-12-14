package de.serpentsoftware.tvremote;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.junit.Test;

public class ProtoTest {
    @Test
    public void keyInjectMatchesProtobufEncoding() {
        // remote_key_inject { key_code: KEYCODE_DPAD_UP (19) direction: SHORT (3) }, as protoc encodes it
        byte[] msg = new Proto.Writer().message(10, new Proto.Writer().varint(1, 19).varint(2, 3)).toByteArray();
        assertArrayEquals(new byte[] {0x52, 0x04, 0x08, 0x13, 0x10, 0x03}, msg);
    }

    @Test
    public void roundTripsNestedMessagesAndFrames() throws Exception {
        byte[] msg = new Proto.Writer()
                .varint(1, 300)
                .message(50, new Proto.Writer().varint(7, 12).varint(6, 100).bool(8, true))
                .string(3, "Grüße")
                .toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Proto.writeFrame(out, msg);
        Proto.Msg m = Proto.Msg.parse(Proto.readFrame(new ByteArrayInputStream(out.toByteArray())));
        assertEquals(300, m.getInt(1));
        assertEquals("Grüße", m.getString(3));
        Proto.Msg v = m.getMessage(50);
        assertEquals(12, v.getInt(7));
        assertEquals(100, v.getInt(6));
        assertTrue(v.getBool(8));
        assertEquals(0, v.getInt(99));
    }
}
