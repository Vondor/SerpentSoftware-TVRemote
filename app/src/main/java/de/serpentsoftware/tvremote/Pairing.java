package de.serpentsoftware.tvremote;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Pairing over port 6467 (the "polo" protocol). {@link #start} makes the TV show a
 * six-character code; {@link #finish} sends the secret derived from that code.
 */
final class Pairing implements Closeable {
    static final int PORT = 6467;

    // OuterMessage fields
    private static final int F_VERSION = 1, F_STATUS = 2, F_PAIRING_REQUEST = 10, F_PAIRING_REQUEST_ACK = 11,
            F_OPTIONS = 20, F_CONFIGURATION = 30, F_CONFIGURATION_ACK = 31, F_SECRET = 40, F_SECRET_ACK = 41;
    private static final int STATUS_OK = 200, STATUS_BAD_SECRET = 402;
    private static final int ENCODING_HEX = 3, ROLE_INPUT = 1, CODE_LENGTH = 6;

    static final class PairingException extends IOException {
        final boolean wrongCode;

        PairingException(String message, boolean wrongCode) {
            super(message);
            this.wrongCode = wrongCode;
        }
    }

    private final SSLSocket socket;
    private final InputStream in;
    private final OutputStream out;
    private final RSAPublicKey clientKey;

    private Pairing(SSLSocket socket, RSAPublicKey clientKey) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
        this.clientKey = clientKey;
    }

    /** Connects and runs the handshake up to the point where the TV shows the code. */
    static Pairing start(SSLSocketFactory factory, String host, RSAPublicKey clientKey, String clientName)
            throws IOException {
        SSLSocket s = (SSLSocket) factory.createSocket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 5000);
            s.setSoTimeout(15000);
            s.startHandshake();
            Pairing p = new Pairing(s, clientKey);
            p.send(new Proto.Writer().message(F_PAIRING_REQUEST,
                    new Proto.Writer().string(1, "atvremote").string(2, clientName)));
            p.expect(F_PAIRING_REQUEST_ACK);
            Proto.Writer encoding = new Proto.Writer().varint(1, ENCODING_HEX).varint(2, CODE_LENGTH);
            p.send(new Proto.Writer().message(F_OPTIONS,
                    new Proto.Writer().message(1, encoding).varint(3, ROLE_INPUT)));
            p.expect(F_OPTIONS);
            p.send(new Proto.Writer().message(F_CONFIGURATION,
                    new Proto.Writer().message(1, encoding).varint(2, ROLE_INPUT)));
            p.expect(F_CONFIGURATION_ACK);
            // The TV now shows the code and waits up to about a minute.
            s.setSoTimeout(60000);
            return p;
        } catch (IOException | RuntimeException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    /** Sends the secret for the code on screen. Returns the TV's certificate, to pin later. */
    X509Certificate finish(String code) throws IOException {
        code = code.trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[0-9A-F]{6}")) throw new PairingException("code must be 6 hex characters", true);
        Certificate[] chain = socket.getSession().getPeerCertificates();
        X509Certificate server = (X509Certificate) chain[0];
        byte[] secret = secret(clientKey, (RSAPublicKey) server.getPublicKey(), code);
        if ((secret[0] & 0xFF) != Integer.parseInt(code.substring(0, 2), 16)) {
            throw new PairingException("wrong code", true);
        }
        send(new Proto.Writer().message(F_SECRET, new Proto.Writer().bytes(1, secret)));
        expect(F_SECRET_ACK);
        return server;
    }

    /** SHA-256 over both keys' modulus and exponent, then the code's last four hex digits. */
    static byte[] secret(RSAPublicKey client, RSAPublicKey server, String code) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(unsigned(client.getModulus()));
            sha.update(unsigned(client.getPublicExponent()));
            sha.update(unsigned(server.getModulus()));
            sha.update(unsigned(server.getPublicExponent()));
            sha.update(hex(code.substring(2)));
            return sha.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Big-endian bytes without the sign byte BigInteger adds. */
    static byte[] unsigned(BigInteger v) {
        byte[] b = v.toByteArray();
        if (b.length > 1 && b[0] == 0) {
            byte[] r = new byte[b.length - 1];
            System.arraycopy(b, 1, r, 0, r.length);
            return r;
        }
        return b;
    }

    static byte[] hex(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return r;
    }

    private void send(Proto.Writer body) throws IOException {
        byte[] msg = new Proto.Writer().varint(F_VERSION, 2).varint(F_STATUS, STATUS_OK).toByteArray();
        byte[] rest = body.toByteArray();
        byte[] all = new byte[msg.length + rest.length];
        System.arraycopy(msg, 0, all, 0, msg.length);
        System.arraycopy(rest, 0, all, msg.length, rest.length);
        Proto.writeFrame(out, all);
    }

    private void expect(int field) throws IOException {
        Proto.Msg m = Proto.Msg.parse(Proto.readFrame(in));
        int status = m.getInt(F_STATUS);
        if (status != STATUS_OK) {
            throw new PairingException("TV answered status " + status, status == STATUS_BAD_SECRET);
        }
        if (!m.has(field)) throw new PairingException("unexpected answer from the TV", false);
    }

    @Override
    public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
