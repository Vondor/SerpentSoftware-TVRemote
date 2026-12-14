package de.serpentsoftware.tvremote;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The command channel on port 6466. One reader thread answers the TV's configure,
 * set-active and ping messages and reports power, volume and the foreground app.
 * Sends are synchronised and may come from any thread except the UI thread.
 */
final class RemoteConnection {
    static final int PORT = 6466;

    // RemoteMessage fields
    private static final int F_CONFIGURE = 1, F_SET_ACTIVE = 2, F_ERROR = 3, F_PING_REQUEST = 8, F_PING_RESPONSE = 9,
            F_KEY_INJECT = 10, F_IME_KEY_INJECT = 20, F_IME_BATCH_EDIT = 21, F_IME_SHOW_REQUEST = 22, F_START = 40,
            F_SET_VOLUME = 50, F_APP_LINK = 90;

    // Feature bits for remote_configure.code1
    private static final int FEATURE_PING = 1, FEATURE_KEY = 2, FEATURE_IME = 4, FEATURE_POWER = 32,
            FEATURE_VOLUME = 64, FEATURE_APP_LINK = 512;
    private static final int WANTED = FEATURE_PING | FEATURE_KEY | FEATURE_IME | FEATURE_POWER | FEATURE_VOLUME
            | FEATURE_APP_LINK;

    static final int DIRECTION_START_LONG = 1, DIRECTION_END_LONG = 2, DIRECTION_SHORT = 3;

    interface Listener {
        void onReady();

        void onPower(boolean on);

        void onVolume(int level, int max, boolean muted);

        void onApp(String packageName);

        /** Called once, from the reader thread, when the connection ends for any reason. */
        void onClosed(Exception cause);
    }

    /** Thrown when the TV rejects our certificate, or shows a different one: it may not know this phone any more. */
    static final class NotPairedException extends IOException {
        NotPairedException(Throwable cause) {
            super("not paired", cause);
        }
    }

    /** TLS alerts and errors that mean "this TV does not accept this phone", as Conscrypt and the JDK spell them. */
    private static final String[] REJECTIONS = {
        "bad_certificate", "bad certificate", "certificate_unknown", "certificate unknown", "unknown_ca",
        "unknown ca", "certificate_required", "certificate required", "access_denied", "access denied",
        "certificate_revoked", "certificate revoked", "unsupported_certificate", "unsupported certificate",
        Identity.CERT_CHANGED,
    };

    /**
     * True only if the error says the TV refused this phone's certificate, or the TV's certificate is not the
     * paired one. Resets, timeouts and connections closed while a TV wakes up are not rejections: those
     * are retried, and the pairing is kept.
     */
    static boolean isRejection(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String m = t.getMessage();
            if (m == null) continue;
            String lower = m.toLowerCase(java.util.Locale.ROOT);
            for (String r : REJECTIONS) if (lower.contains(r.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    private final SSLSocket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Listener listener;
    private final String model, vendor;
    private volatile boolean closed;
    private int features = WANTED;
    private int imeCounter, fieldCounter;
    private boolean haveImeCounter, haveFieldCounter;

    private RemoteConnection(SSLSocket socket, Listener listener, String model, String vendor) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
        this.listener = listener;
        this.model = model;
        this.vendor = vendor;
    }

    static RemoteConnection open(SSLSocketFactory factory, String host, String model, String vendor,
            Listener listener)
            throws IOException {
        SSLSocket s = (SSLSocket) factory.createSocket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 5000);
            // The TV pings every 5 s; three missed pings mean it is gone.
            s.setSoTimeout(16000);
            try {
                s.startHandshake();
            } catch (javax.net.ssl.SSLException e) {
                if (isRejection(e)) throw new NotPairedException(e);
                throw e;
            }
        } catch (IOException | RuntimeException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
        RemoteConnection c = new RemoteConnection(s, listener, model, vendor);
        Thread t = new Thread(c::readLoop, "tv-remote-reader");
        t.setDaemon(true);
        t.start();
        return c;
    }

    private void readLoop() {
        Exception cause = null;
        boolean gotMessage = false;
        try {
            while (!closed) {
                byte[] frame = Proto.readFrame(in);
                gotMessage = true;
                handle(Proto.Msg.parse(frame));
            }
        } catch (javax.net.ssl.SSLException e) {
            // A TV that dropped our pairing ends the TLS session before its first message (TLS 1.3 checks
            // the client certificate after the handshake). A TLS error later is just a broken connection.
            cause = !gotMessage && !closed && isRejection(e) ? new NotPairedException(e) : e;
        } catch (Exception e) {
            cause = e;
        } finally {
            close();
            listener.onClosed(cause);
        }
    }

    private void handle(Proto.Msg m) throws IOException {
        if (m.has(F_CONFIGURE)) {
            Proto.Msg cfg = m.getMessage(F_CONFIGURE);
            features = WANTED & cfg.getInt(1);
            Proto.Writer info = new Proto.Writer()
                    .string(1, model).string(2, vendor)
                    .varint(3, 1).string(4, "1")
                    .string(5, "atvremote").string(6, "1.0.0");
            send(new Proto.Writer().message(F_CONFIGURE, new Proto.Writer().varint(1, features).message(2, info)));
        } else if (m.has(F_SET_ACTIVE)) {
            send(new Proto.Writer().message(F_SET_ACTIVE, new Proto.Writer().varint(1, features)));
        } else if (m.has(F_PING_REQUEST)) {
            Proto.Msg ping = m.getMessage(F_PING_REQUEST);
            send(new Proto.Writer().message(F_PING_RESPONSE, new Proto.Writer().varint(1, ping.getInt(1))));
        } else if (m.has(F_START)) {
            listener.onReady();
            listener.onPower(m.getMessage(F_START).getBool(1));
        } else if (m.has(F_SET_VOLUME)) {
            Proto.Msg v = m.getMessage(F_SET_VOLUME);
            listener.onVolume(v.getInt(7), v.getInt(6), v.getBool(8));
        } else if (m.has(F_IME_KEY_INJECT)) {
            Proto.Msg ime = m.getMessage(F_IME_KEY_INJECT);
            Proto.Msg app = ime.getMessage(1);
            synchronized (this) {
                imeCounter = app.getInt(1);
                fieldCounter = ime.getMessage(2).getInt(1);
                haveImeCounter = imeCounter != 0;
                haveFieldCounter = fieldCounter != 0;
            }
            String pkg = app.getString(12);
            if (!pkg.isEmpty()) listener.onApp(pkg);
        } else if (m.has(F_IME_SHOW_REQUEST)) {
            Proto.Msg show = m.getMessage(F_IME_SHOW_REQUEST);
            if (show.has(2)) {
                synchronized (this) {
                    fieldCounter = show.getMessage(2).getInt(1);
                    haveFieldCounter = true;
                }
            }
        } else if (m.has(F_IME_BATCH_EDIT)) {
            Proto.Msg edit = m.getMessage(F_IME_BATCH_EDIT);
            synchronized (this) {
                if (!haveImeCounter) imeCounter = edit.getInt(1);
                if (!haveFieldCounter) fieldCounter = edit.getInt(2);
            }
        }
        // F_ERROR and anything else: nothing to answer.
    }

    void key(int keyCode, int direction) throws IOException {
        send(new Proto.Writer().message(F_KEY_INJECT,
                new Proto.Writer().varint(1, keyCode).varint(2, direction)));
    }

    void key(int keyCode) throws IOException {
        key(keyCode, DIRECTION_SHORT);
    }

    /** Types text into the focused field on the TV, at the cursor. */
    void text(String text) throws IOException {
        int ime, field;
        synchronized (this) {
            ime = imeCounter;
            field = fieldCounter;
        }
        Proto.Writer object = new Proto.Writer()
                .varint(1, text.length()).varint(2, text.length()).string(3, text);
        Proto.Writer edit = new Proto.Writer().varint(1, 1).message(2, object);
        send(new Proto.Writer().message(F_IME_BATCH_EDIT,
                new Proto.Writer().varint(1, ime).varint(2, field).message(3, edit)));
    }

    /** Opens a link on the TV: an app's deep link or https://play.google.com/store/apps/details?id=... */
    void launch(String appLink) throws IOException {
        send(new Proto.Writer().message(F_APP_LINK, new Proto.Writer().string(1, appLink)));
    }

    private synchronized void send(Proto.Writer msg) throws IOException {
        if (closed) throw new IOException("not connected");
        Proto.writeFrame(out, msg.toByteArray());
    }

    boolean isOpen() {
        return !closed;
    }

    void close() {
        closed = true;
        try { socket.close(); } catch (IOException ignored) { }
    }
}
