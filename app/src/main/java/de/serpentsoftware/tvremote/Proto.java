package de.serpentsoftware.tvremote;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Just enough protobuf for the Android TV Remote v2 messages, so the app needs no
 * protobuf library. Writer builds a message; Msg parses one. Every message on the
 * wire is prefixed with its length as a varint.
 */
final class Proto {
    private Proto() {}

    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Writer varint(int field, long value) {
            tag(field, 0);
            writeVarint(out, value);
            return this;
        }

        Writer bool(int field, boolean value) {
            return varint(field, value ? 1 : 0);
        }

        Writer bytes(int field, byte[] value) {
            tag(field, 2);
            writeVarint(out, value.length);
            out.write(value, 0, value.length);
            return this;
        }

        Writer string(int field, String value) {
            return bytes(field, value.getBytes(StandardCharsets.UTF_8));
        }

        Writer message(int field, Writer value) {
            return bytes(field, value.toByteArray());
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }

        private void tag(int field, int wireType) {
            writeVarint(out, ((long) field << 3) | wireType);
        }
    }

    /** A parsed message: each field number maps to its values (Long for varints, byte[] for the rest). */
    static final class Msg {
        private final Map<Integer, List<Object>> fields = new LinkedHashMap<>();

        static Msg parse(byte[] data) throws IOException {
            Msg m = new Msg();
            int[] pos = {0};
            while (pos[0] < data.length) {
                long key = readVarint(data, pos);
                int field = (int) (key >>> 3);
                int type = (int) (key & 7);
                Object value;
                switch (type) {
                    case 0:
                        value = readVarint(data, pos);
                        break;
                    case 1:
                        value = slice(data, pos, 8);
                        break;
                    case 2:
                        value = slice(data, pos, (int) readVarint(data, pos));
                        break;
                    case 5:
                        value = slice(data, pos, 4);
                        break;
                    default:
                        throw new IOException("unsupported wire type " + type);
                }
                m.fields.computeIfAbsent(field, k -> new ArrayList<>()).add(value);
            }
            return m;
        }

        boolean has(int field) {
            return fields.containsKey(field);
        }

        long getLong(int field) {
            List<Object> v = fields.get(field);
            return v != null && v.get(0) instanceof Long ? (Long) v.get(0) : 0;
        }

        int getInt(int field) {
            return (int) getLong(field);
        }

        boolean getBool(int field) {
            return getLong(field) != 0;
        }

        byte[] getBytes(int field) {
            List<Object> v = fields.get(field);
            return v != null && v.get(0) instanceof byte[] ? (byte[]) v.get(0) : new byte[0];
        }

        String getString(int field) {
            return new String(getBytes(field), StandardCharsets.UTF_8);
        }

        Msg getMessage(int field) throws IOException {
            return parse(getBytes(field));
        }

        private static byte[] slice(byte[] data, int[] pos, int len) throws IOException {
            if (len < 0 || pos[0] + len > data.length) throw new IOException("truncated message");
            byte[] r = new byte[len];
            System.arraycopy(data, pos[0], r, 0, len);
            pos[0] += len;
            return r;
        }
    }

    static void writeVarint(ByteArrayOutputStream out, long value) {
        while ((value & ~0x7FL) != 0) {
            out.write((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }

    static long readVarint(byte[] data, int[] pos) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= data.length) throw new IOException("truncated varint");
            int b = data[pos[0]++] & 0xFF;
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
        }
        throw new IOException("varint too long");
    }

    /** Writes one length-prefixed message. */
    static void writeFrame(OutputStream out, byte[] message) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream(message.length + 5);
        writeVarint(frame, message.length);
        frame.write(message, 0, message.length);
        out.write(frame.toByteArray());
        out.flush();
    }

    /** Reads one length-prefixed message; blocks until it is complete. */
    static byte[] readFrame(InputStream in) throws IOException {
        long len = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.read();
            if (b < 0) throw new EOFException("connection closed");
            len |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            if (shift > 28) throw new IOException("frame length too long");
        }
        if (len > 1 << 20) throw new IOException("frame too large: " + len);
        byte[] data = new byte[(int) len];
        int off = 0;
        while (off < data.length) {
            int n = in.read(data, off, data.length - off);
            if (n < 0) throw new EOFException("connection closed");
            off += n;
        }
        return data;
    }
}
