package de.serpentsoftware.tvremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLSocket;

/**
 * The remote. All network work runs on one background thread ({@link #net}), so
 * sends keep their order; everything that touches views runs on the main thread.
 */
public class MainActivity extends Activity {
    private static final long REPEAT_DELAY_MS = 400, REPEAT_INTERVAL_MS = 110;
    private static final String LAUNCH_SETTINGS = "com.android.tv.settings", LAUNCH_INPUTS = "com.gathin.tvhome.inputs";
    private static final long RECONNECT_MIN_MS = 1000, RECONNECT_MAX_MS = 30000;
    /** After a wake packet: when to look for the TV again (it is back on the network in about 5 s). */
    private static final long WAKE_RECONNECT_MS = 3000;
    /** How long to look for a TV that answers no more at its saved address. */
    private static final long RELOCATE_MS = 8000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    /** App list and tile downloads, so they never hold up a key press. */
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private Devices devices;
    private Discovery discovery;
    /** Its own discovery, so looking for a moved TV never disturbs the "+" dialog's search. */
    private Discovery relocator;
    private boolean relocating;
    private LinearLayout tvBar;
    private TextView status, appsTitle, appsCount, appsHint;
    private LinearLayout appGrid;
    private String statusText = "", volumeText = "";
    private int appsGeneration;

    // Only touched on the net thread.
    private Identity identity;
    private RemoteConnection conn;
    private Pairing pairing;
    /** Bumped on every (re)connect; callbacks from an older connection are ignored. */
    private volatile int generation;
    /** Id of the connection now in {@link #conn}, 0 for none: only that connection may change the status. */
    private volatile int currentConnId;
    private int connCounter;
    /** Background reconnect after a dropped connection (main thread). */
    private long reconnectDelayMs = RECONNECT_MIN_MS;
    private final Runnable reconnect = () -> net.execute(this::reconnectNow);
    private volatile boolean started;
    /** The TV's last reported power state: null while unknown. */
    private volatile Boolean tvOn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        devices = new Devices(this);
        discovery = new Discovery(this);
        relocator = new Discovery(this);
        tvBar = findViewById(R.id.tvBar);
        status = findViewById(R.id.status);
        appsTitle = findViewById(R.id.appsTitle);
        appsCount = findViewById(R.id.appsCount);
        appsHint = findViewById(R.id.appsHint);
        appGrid = findViewById(R.id.appGrid);
        wireKeys(findViewById(R.id.root));
        fitDpad();
        // Settings opens the full system settings and Source the Inputs list, through the Vetro launcher
        // (AppLaunchActivity): the plain keys only reach the quick picture/sound panel, or nothing, on the JVC.
        // Holding Settings still sends the key, for that quick panel.
        View settings = findViewById(R.id.settings);
        settings.setOnClickListener(v -> {
            haptic(v);
            sendLaunch(LAUNCH_SETTINGS, v);
        });
        settings.setOnLongClickListener(v -> {
            haptic(v);
            sendKey(KeyEvent.KEYCODE_SETTINGS, v);
            return true;
        });
        // Power wakes a TV in standby that has left the network with Wake-on-LAN (replaces the plain key).
        findViewById(R.id.power).setOnClickListener(v -> {
            haptic(v);
            pressPower(v);
        });
        findViewById(R.id.input).setOnClickListener(v -> {
            haptic(v);
            sendLaunch(LAUNCH_INPUTS, v);
        });
        try {
            TextView version = findViewById(R.id.version);
            version.setText(getString(R.string.app_name) + " "
                    + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
        }
        findViewById(R.id.keyboard).setOnClickListener(v -> {
            haptic(v);
            showTextDialog();
        });
        buildTvBar();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        connect();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        main.removeCallbacks(reconnect);
        generation++;
        net.execute(this::closeConnection);
        discovery.stop();
        stopRelocating();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        net.shutdown();
        io.shutdown();
    }

    /** Shrinks the D-pad on narrow phones so the volume column always fits beside it. */
    private void fitDpad() {
        int screen = getResources().getDisplayMetrics().widthPixels;
        int size = Math.min(dp(280), screen - 2 * dp(16) - dp(56) - dp(16));
        View dpad = findViewById(R.id.dpad);
        ViewGroup.LayoutParams lp = dpad.getLayoutParams();
        lp.width = size;
        lp.height = size;
        dpad.setLayoutParams(lp);
        View ok = findViewById(R.id.ok);
        ViewGroup.LayoutParams okp = ok.getLayoutParams();
        okp.width = size * 104 / 280;
        okp.height = okp.width;
        ok.setLayoutParams(okp);
    }

    // ---- keys ----

    private void wireKeys(View v) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) wireKeys(g.getChildAt(i));
            return;
        }
        Object tag = v.getTag();
        if (!(tag instanceof String)) return;
        String t = (String) tag;
        boolean repeat = t.endsWith("r");
        int code = Integer.parseInt(repeat ? t.substring(0, t.length() - 1) : t);
        if (repeat) {
            v.setOnTouchListener(new RepeatListener(code));
        } else {
            v.setOnClickListener(b -> {
                haptic(b);
                sendKey(code, b);
            });
        }
    }

    /** Sends the key on press, then again every {@link #REPEAT_INTERVAL_MS} while held. */
    private final class RepeatListener implements View.OnTouchListener {
        private final int code;
        private View view;
        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                sendKey(code, view);
                main.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };

        RepeatListener(int code) {
            this.code = code;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view = v;
                    v.setPressed(true);
                    haptic(v);
                    sendKey(code, v);
                    main.postDelayed(tick, REPEAT_DELAY_MS);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.performClick();
                    // fall through
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    main.removeCallbacks(tick);
                    return true;
                default:
                    return true;
            }
        }
    }

    /** The phone's own volume buttons control the TV while the app is open. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if ((k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) && currentPaired()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) sendKey(k, null);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean currentPaired() {
        Devices.Tv tv = devices.current();
        return tv != null && tv.paired();
    }

    private void haptic(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void sendKey(int code, View pressed) {
        if (!currentPaired()) {
            showStatus();
            Highlight.flash(pressed, false);
            return;
        }
        send(c -> c.key(code), pressed);
    }

    /** Opens an app on the TV by package name (or one of the launcher's LAUNCH_* ids). */
    private void sendLaunch(String pkg, View pressed) {
        if (!currentPaired()) {
            showStatus();
            Highlight.flash(pressed, false);
            return;
        }
        send(c -> c.launch("market://launch?id=" + pkg), pressed);
    }

    private interface Command {
        void run(RemoteConnection c) throws IOException;
    }

    /**
     * Runs a command on the net thread, reconnecting once if the connection dropped. The pressed view
     * (may be null) lights up blue once the command went out, red if it could not be sent.
     */
    private void send(Command cmd, View pressed) {
        net.execute(() -> {
            boolean sent = false;
            for (int attempt = 0; attempt < 2 && !sent; attempt++) {
                try {
                    if (conn == null || !conn.isOpen()) openConnection(generation);
                    if (conn == null) break;
                    cmd.run(conn);
                    sent = true;
                } catch (IOException e) {
                    closeConnection();
                }
            }
            boolean ok = sent;
            main.post(() -> Highlight.flash(pressed, ok));
        });
    }

    // ---- power and wake ----

    /**
     * Power toggles the TV while it is connected and on. A TV in standby has left the network after
     * about 10 s; then Power sends a Wake-on-LAN packet to its MAC address and connects again.
     */
    private void pressPower(View pressed) {
        Devices.Tv tv = devices.current();
        if (tv == null || !tv.paired()) {
            showStatus();
            Highlight.flash(pressed, false);
            return;
        }
        boolean knownOff = Boolean.FALSE.equals(tvOn);
        String mac = tv.mac, host = tv.host;
        net.execute(() -> {
            boolean open = conn != null && conn.isOpen();
            if (open && !knownOff) {
                try {
                    conn.key(KeyEvent.KEYCODE_POWER);
                    main.post(() -> Highlight.flash(pressed, true));
                    return;
                } catch (IOException e) {
                    closeConnection();
                    open = false;
                }
            }
            if (mac != null) {
                boolean ok;
                try {
                    Wol.send(mac, host);
                    ok = true;
                } catch (IOException e) {
                    ok = false;
                }
                // Still connected in the first seconds of standby: the key wakes it at once.
                if (open) {
                    try {
                        conn.key(KeyEvent.KEYCODE_WAKEUP);
                    } catch (IOException e) {
                        closeConnection();
                    }
                }
                boolean sent = ok;
                main.post(() -> {
                    Highlight.flash(pressed, sent);
                    if (!sent) return;
                    setStatus(getString(R.string.status_waking, tv.name));
                    reconnectDelayMs = RECONNECT_MIN_MS;
                    main.removeCallbacks(reconnect);
                    main.postDelayed(reconnect, WAKE_RECONNECT_MS);
                });
                return;
            }
            // No MAC address: only the key, which reaches the TV while it is still on the network.
            if (!open) openConnection(generation);
            boolean sent = false;
            if (conn != null && conn.isOpen()) {
                try {
                    conn.key(KeyEvent.KEYCODE_POWER);
                    sent = true;
                } catch (IOException e) {
                    closeConnection();
                }
            }
            boolean ok = sent;
            main.post(() -> {
                Highlight.flash(pressed, ok);
                // Not reachable and no MAC address to wake it with: ask for it now, then wake.
                if (!ok) askMac(tv, getString(R.string.wake_no_mac, tv.name), () -> pressPower(pressed));
            });
        });
    }

    /** Asks for the TV's MAC address for Wake-on-LAN; runs then (may be null) once a valid one is saved. */
    private void askMac(Devices.Tv tv, String message, Runnable then) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setSingleLine(true);
        e.setHint("12:34:56:ab:cd:ef");
        if (tv.mac != null) e.setText(tv.mac);
        e.setSelection(e.getText().length());
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.mac_title, tv.name))
                .setView(padded(e))
                .setPositiveButton(R.string.save, (di, w) -> {
                    String mac = Wol.normalize(e.getText().toString());
                    if (mac == null) {
                        Toast.makeText(this, R.string.mac_invalid, Toast.LENGTH_LONG).show();
                        return;
                    }
                    tv.mac = mac;
                    devices.save();
                    if (then != null) then.run();
                })
                .setNegativeButton(R.string.cancel, null);
        if (message != null) b.setMessage(message);
        showWithKeyboard(b.create(), e);
    }

    // ---- a TV that moved to another address ----

    /**
     * Main thread. The TV answers no more at its saved address: look for Android TVs on the network and
     * take the one whose certificate matches the paired one (a new router lease changes the address).
     */
    private void relocate(Devices.Tv tv) {
        if (relocating || !tv.paired()) return;
        relocating = true;
        String pin = tv.pin, old = tv.host;
        relocator.start((name, host, castOnly) -> {
            if (host.equals(old)) return;
            io.execute(() -> {
                if (!sameTv(pin, host)) return;
                main.post(() -> {
                    if (!relocating || !old.equals(tv.host) || !pin.equals(tv.pin)) return;
                    stopRelocating();
                    tv.host = host;
                    devices.save();
                    Toast.makeText(this, getString(R.string.tv_moved, tv.name, host), Toast.LENGTH_SHORT).show();
                    if (tv == devices.current()) connect();
                });
            });
        });
        main.postDelayed(this::stopRelocating, RELOCATE_MS);
    }

    private void stopRelocating() {
        if (!relocating) return;
        relocating = false;
        relocator.stop();
    }

    /** Any thread. True if the TV at host shows the certificate this phone paired with. */
    private boolean sameTv(String pin, String host) {
        try (SSLSocket s = (SSLSocket) identity().socketFactory(pin).createSocket()) {
            s.connect(new InetSocketAddress(host, RemoteConnection.PORT), 3000);
            s.setSoTimeout(3000);
            s.startHandshake();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- connection ----

    private void connect() {
        int gen = ++generation;
        main.removeCallbacks(reconnect);
        reconnectDelayMs = RECONNECT_MIN_MS;
        showStatus();
        loadApps();
        net.execute(() -> {
            closeConnection();
            if (started) openConnection(gen);
        });
    }

    /** Net thread only. Leaves {@link #conn} null on failure and reports why. */
    private void openConnection(int gen) {
        Devices.Tv tv = devices.current();
        if (tv == null || !tv.paired() || gen != generation) return;
        main.post(() -> {
            if (gen == generation) setStatus(getString(R.string.status_connecting, tv.name));
        });
        int id = ++connCounter;
        currentConnId = id;
        tvOn = null;
        try {
            conn = RemoteConnection.open(identity().socketFactory(tv.pin), tv.host, Build.MODEL,
                    Build.MANUFACTURER, new ConnListener(gen, id, tv));
            // The TV accepted this phone's certificate: commands work from here on.
            main.post(() -> {
                if (gen == generation && id == currentConnId) {
                    reconnectDelayMs = RECONNECT_MIN_MS;
                    rejections.remove(tv);
                    setStatus(getString(R.string.status_connected, tv.name));
                }
            });
        } catch (RemoteConnection.NotPairedException e) {
            currentConnId = 0;
            main.post(() -> {
                if (gen == generation) rejected(tv);
            });
        } catch (Exception e) {
            currentConnId = 0;
            main.post(() -> {
                if (gen != generation) return;
                setStatus(getString(R.string.status_unreachable, tv.name));
                scheduleReconnect();
                relocate(tv);
            });
        }
    }

    /** Net thread. Callbacks of the closed connection are ignored from here on. */
    private void closeConnection() {
        currentConnId = 0;
        if (conn != null) conn.close();
        conn = null;
    }

    /** Net thread: opens the connection again unless one is already up. */
    private void reconnectNow() {
        if (started && (conn == null || !conn.isOpen())) openConnection(generation);
    }

    /** Main thread: try again in the background, waiting longer after each failure (1 s up to 30 s). */
    private void scheduleReconnect() {
        if (!started) return;
        main.removeCallbacks(reconnect);
        main.postDelayed(reconnect, reconnectDelayMs);
        reconnectDelayMs = Math.min(RECONNECT_MAX_MS, reconnectDelayMs * 2);
    }

    private synchronized Identity identity() throws Exception {
        if (identity == null) identity = Identity.loadOrCreate(getFilesDir());
        return identity;
    }

    private final class ConnListener implements RemoteConnection.Listener {
        private final int gen, id;
        private final Devices.Tv tv;

        ConnListener(int gen, int id, Devices.Tv tv) {
            this.gen = gen;
            this.id = id;
            this.tv = tv;
        }

        /** Runs r on the main thread only while this is still the current connection. */
        private void ui(Runnable r) {
            main.post(() -> {
                if (gen == generation && id == currentConnId) r.run();
            });
        }

        @Override
        public void onReady() {
            ui(() -> setStatus(getString(R.string.status_connected, tv.name)));
        }

        @Override
        public void onPower(boolean on) {
            ui(() -> tvOn = on);
            ui(() -> setStatus(getString(on ? R.string.status_connected : R.string.status_off, tv.name)));
        }

        @Override
        public void onVolume(int level, int max, boolean muted) {
            ui(() -> setVolume(muted ? getString(R.string.volume_muted)
                    : getString(R.string.volume_level, level)));
        }

        @Override
        public void onApp(String packageName) {
        }

        @Override
        public void onClosed(Exception cause) {
            if (cause instanceof RemoteConnection.NotPairedException) {
                ui(() -> {
                    currentConnId = 0;
                    setVolume("");
                    if (started) rejected(tv);
                });
            } else {
                ui(() -> {
                    currentConnId = 0;
                    setVolume("");
                    if (!started) return;
                    setStatus(getString(R.string.status_connecting, tv.name));
                    scheduleReconnect();
                });
            }
        }
    }

    /** How often in a row each TV refused this phone; reset by the next accepted connection. */
    private final java.util.Map<Devices.Tv, Integer> rejections = new java.util.HashMap<>();
    private static final int REJECTIONS_BEFORE_ASKING = 3;
    private AlertDialog repairDialog;

    /**
     * Main thread. The TV refused this phone, or showed another certificate. The pairing is never deleted
     * here: a TV waking from standby can refuse a connection or two. After three refusals in a row the
     * app asks whether to pair again.
     */
    private void rejected(Devices.Tv tv) {
        int n = rejections.getOrDefault(tv, 0) + 1;
        rejections.put(tv, n);
        if (n < REJECTIONS_BEFORE_ASKING) {
            setStatus(getString(R.string.status_connecting, tv.name));
            scheduleReconnect();
            return;
        }
        setStatus(getString(R.string.status_refused, tv.name));
        if (repairDialog != null && repairDialog.isShowing()) return;
        repairDialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.repair_title, tv.name))
                .setMessage(R.string.repair_message)
                .setPositiveButton(R.string.tv_menu_pair, (d, w) -> {
                    rejections.remove(tv);
                    startPairing(tv);
                })
                .setNegativeButton(R.string.repair_later, (d, w) -> {
                    rejections.remove(tv);
                    scheduleReconnect();
                })
                .show();
    }

    private void showStatus() {
        Devices.Tv tv = devices.current();
        if (tv == null) setStatus(getString(R.string.status_no_tv));
        else if (!tv.paired()) setStatus(getString(R.string.status_not_paired, tv.name));
        else setStatus(getString(R.string.status_connecting, tv.name));
        setVolume("");
    }

    private void setStatus(String s) {
        statusText = s;
        status.setText(volumeText.isEmpty() ? s : s + "  \u00B7  " + volumeText);
    }

    private void setVolume(String v) {
        volumeText = v;
        setStatus(statusText);
    }

    // ---- app grid ----

    private static final int APP_COLUMNS = 3;

    /** Shows the cached apps of the selected TV at once, then fetches the current list from it. */
    private void loadApps() {
        Devices.Tv tv = devices.current();
        int gen = ++appsGeneration;
        if (tv == null) {
            renderApps(null, new ArrayList<>(), new ArrayList<>(), false);
            return;
        }
        TvApps source = new TvApps(getFilesDir(), tv.host);
        io.execute(() -> {
            List<TvApps.App> cached = source.cached();
            List<Bitmap> art = decode(cached);
            main.post(() -> { if (gen == appsGeneration) renderApps(tv, cached, art, false); });
            try {
                List<TvApps.App> fresh = source.refresh();
                List<Bitmap> freshArt = decode(fresh);
                main.post(() -> { if (gen == appsGeneration) renderApps(tv, fresh, freshArt, false); });
            } catch (Exception e) {
                if (cached.isEmpty()) {
                    main.post(() -> { if (gen == appsGeneration) renderApps(tv, cached, art, true); });
                }
            }
        });
    }

    private static List<Bitmap> decode(List<TvApps.App> apps) {
        List<Bitmap> art = new ArrayList<>();
        for (TvApps.App a : apps) art.add(a.bitmap());
        return art;
    }

    private void renderApps(Devices.Tv tv, List<TvApps.App> apps, List<Bitmap> art, boolean unavailable) {
        appGrid.removeAllViews();
        appsTitle.setText(tv == null ? "" : getString(R.string.apps_title, tv.name));
        appsCount.setText(apps.isEmpty() ? "" : getString(R.string.apps_count, apps.size()));
        appsHint.setText(unavailable ? getString(R.string.apps_unavailable)
                : apps.isEmpty() ? "" : getString(R.string.apps_hint));
        findViewById(R.id.appsCard).setVisibility(tv == null ? View.GONE : View.VISIBLE);
        // Card inner width: screen minus the page padding (16 dp) and the card padding (14 dp) on both sides.
        int gap = dp(10);
        int inner = getResources().getDisplayMetrics().widthPixels - 2 * dp(16) - 2 * dp(14);
        int cellW = (inner - (APP_COLUMNS - 1) * gap) / APP_COLUMNS;
        int tileH = cellW * 9 / 16;
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % APP_COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rp.topMargin = dp(12);
                appGrid.addView(row, rp);
            }
            row.addView(appTile(apps.get(i), art.get(i), tileH), cellParams(cellW, i % APP_COLUMNS > 0 ? gap : 0));
        }
    }

    private LinearLayout.LayoutParams cellParams(int width, int start) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(start);
        return lp;
    }

    private View appTile(TvApps.App app, Bitmap bitmap, int tileH) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView image = new ImageView(this);
        image.setBackgroundResource(R.drawable.tile_placeholder);
        image.setClipToOutline(true);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (bitmap != null) image.setImageBitmap(bitmap);
        image.setContentDescription(app.label);
        cell.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tileH));
        TextView label = new TextView(this);
        label.setText(app.label);
        label.setTextColor(getColor(R.color.text));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(5);
        cell.addView(label, lp);
        cell.setOnClickListener(v -> {
            haptic(v);
            // Served on the TV by the Vetro launcher's AppLaunchActivity (or the stock launcher).
            sendLaunch(app.pkg, image);
        });
        return cell;
    }

    // ---- TV bar ----

    private void buildTvBar() {
        tvBar.removeAllViews();
        for (int i = 0; i < devices.list.size(); i++) {
            Devices.Tv tv = devices.list.get(i);
            int index = i;
            TextView chip = chip(tv.paired() ? tv.name : tv.name + " •");
            chip.setSelected(i == devices.selected);
            chip.setOnClickListener(v -> {
                haptic(v);
                if (index == devices.selected && !tv.paired()) {
                    startPairing(tv);
                } else if (index != devices.selected) {
                    devices.selected = index;
                    devices.save();
                    buildTvBar();
                    connect();
                    if (!tv.paired()) startPairing(tv);
                }
            });
            chip.setOnLongClickListener(v -> {
                showTvMenu(tv);
                return true;
            });
            tvBar.addView(chip);
        }
        TextView add = chip("+");
        add.setContentDescription(getString(R.string.add_tv));
        add.setOnClickListener(v -> showFindDialog());
        tvBar.addView(add);
    }

    private TextView chip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setBackgroundResource(R.drawable.chip);
        int h = dp(18), v = dp(10);
        t.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    private void showTvMenu(Devices.Tv tv) {
        String[] items = {getString(R.string.tv_menu_pair), getString(R.string.tv_menu_rename),
                getString(R.string.tv_menu_address), getString(R.string.tv_menu_mac),
                getString(R.string.tv_menu_remove)};
        new AlertDialog.Builder(this)
                .setTitle(tv.name + "  ·  " + tv.host + (tv.mac != null ? "\n" + tv.mac : ""))
                .setItems(items, (d, which) -> {
                    if (which == 2) {
                        askText(getString(R.string.manual_title), tv.host,
                                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, host -> {
                                    tv.host = host.trim();
                                    devices.save();
                                    if (tv == devices.current()) connect();
                                });
                    } else if (which == 3) {
                        askMac(tv, null, null);
                    } else if (which == 0) {
                        devices.selected = devices.list.indexOf(tv);
                        devices.save();
                        buildTvBar();
                        startPairing(tv);
                    } else if (which == 1) {
                        askText(getString(R.string.name_title), tv.name, InputType.TYPE_CLASS_TEXT, name -> {
                            tv.name = name;
                            devices.save();
                            buildTvBar();
                            showStatus();
                        });
                    } else {
                        devices.remember(tv);
                        devices.list.remove(tv);
                        devices.selected = 0;
                        devices.save();
                        buildTvBar();
                        connect();
                    }
                })
                .show();
    }

    // ---- adding a TV ----

    private static final long FIND_HINT_MS = 10000;

    /**
     * Lists the TVs found on the network. The status line sits above the list in a custom view:
     * an AlertDialog with both a message and a list shows only the message.
     */
    private void showFindDialog() {
        List<String> labels = new ArrayList<>();
        List<String[]> found = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView state = new TextView(this);
        state.setText(R.string.find_searching);
        state.setTextColor(getColor(R.color.text));
        state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        state.setAlpha(0.7f);
        state.setPadding(dp(24), dp(4), dp(24), dp(8));
        box.addView(state);
        android.widget.ListView list = new android.widget.ListView(this);
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        Runnable hint = () -> state.setText(labels.isEmpty() ? getString(R.string.find_none)
                : getString(R.string.find_found, labels.size()));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.find_title)
                .setView(box)
                .setNeutralButton(R.string.find_manual, (d, w) -> askText(getString(R.string.manual_title),
                        "192.168.", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                        host -> askName(host, host)))
                .setNegativeButton(R.string.cancel, null)
                .setOnDismissListener(d -> {
                    main.removeCallbacks(hint);
                    discovery.stop();
                })
                .create();
        list.setOnItemClickListener((p, v, pos, id) -> {
            dialog.dismiss();
            String[] f = found.get(pos);
            askName(f[0], f[1]);
        });
        dialog.show();
        main.postDelayed(hint, FIND_HINT_MS);
        discovery.start((name, host, castOnly) -> {
            if (seen.contains(host)) return;
            seen.add(host);
            Runnable add = () -> {
                if (!dialog.isShowing()) return;
                found.add(new String[] {name, host});
                Devices.Tv known = devices.byHost(host);
                labels.add(name + "\n" + host + (known != null ? "  ✓ " + known.name : ""));
                adapter.notifyDataSetChanged();
                if (state.getText().toString().equals(getString(R.string.find_none))) hint.run();
            };
            if (!castOnly) {
                add.run();
                return;
            }
            // A Cast device is only a TV for this app if its remote port answers (not a speaker or a stick
            // without the remote service).
            io.execute(() -> {
                if (remotePortOpen(host)) main.post(add);
            });
        });
    }

    /** Any thread. True if the Android TV Remote command port answers at host. */
    private static boolean remotePortOpen(String host) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new InetSocketAddress(host, RemoteConnection.PORT), 1500);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void askName(String suggested, String host) {
        askText(getString(R.string.name_title), suggested, InputType.TYPE_CLASS_TEXT, name -> {
            Devices.Tv tv = devices.byHost(host);
            if (tv == null) {
                tv = new Devices.Tv(name, host, null);
                tv.mac = devices.recallMac(host, null);
                devices.list.add(tv);
            } else {
                tv.name = name;
            }
            devices.selected = devices.list.indexOf(tv);
            devices.save();
            buildTvBar();
            connect();
            if (!tv.paired()) startPairing(tv);
        });
    }

    // ---- pairing ----

    private void startPairing(Devices.Tv tv) {
        setStatus(getString(R.string.status_pairing, tv.name));
        net.execute(() -> {
            closeConnection();
            if (pairing != null) pairing.close();
            try {
                Identity id = identity();
                pairing = Pairing.start(id.socketFactory(null), tv.host, id.publicKey(), Build.MODEL);
                main.post(() -> askCode(tv));
            } catch (Exception e) {
                pairing = null;
                main.post(() -> setStatus(getString(R.string.pair_failed, describe(e))));
            }
        });
    }

    private void askCode(Devices.Tv tv) {
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        code.setFilters(new InputFilter[] {new InputFilter.AllCaps(), new InputFilter.LengthFilter(6)});
        code.setGravity(Gravity.CENTER);
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        code.setLetterSpacing(0.3f);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.pair_title, tv.name))
                .setMessage(R.string.pair_message)
                .setView(padded(code))
                .setPositiveButton(R.string.ok, (di, w) -> finishPairing(tv, code.getText().toString()))
                .setNegativeButton(R.string.cancel, (di, w) -> cancelPairing())
                .setOnCancelListener(di -> cancelPairing())
                .create();
        code.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void afterTextChanged(Editable s) {
                if (s.length() == 6 && d.isShowing()) {
                    d.dismiss();
                    finishPairing(tv, s.toString());
                }
            }
        });
        showWithKeyboard(d, code);
    }

    private void finishPairing(Devices.Tv tv, String code) {
        net.execute(() -> {
            Pairing p = pairing;
            pairing = null;
            if (p == null) return;
            try {
                X509Certificate cert = p.finish(code);
                String pin = Identity.fingerprint(cert);
                main.post(() -> {
                    tv.pin = pin;
                    if (tv.mac == null) tv.mac = devices.recallMac(tv.host, pin);
                    devices.save();
                    buildTvBar();
                    Toast.makeText(this, getString(R.string.pair_done, tv.name), Toast.LENGTH_SHORT).show();
                    connect();
                });
            } catch (Pairing.PairingException e) {
                main.post(() -> {
                    if (e.wrongCode) {
                        Toast.makeText(this, R.string.pair_wrong, Toast.LENGTH_LONG).show();
                        startPairing(tv);
                    } else {
                        setStatus(getString(R.string.pair_failed, describe(e)));
                    }
                });
            } catch (Exception e) {
                main.post(() -> setStatus(getString(R.string.pair_failed, describe(e))));
            } finally {
                p.close();
            }
        });
    }

    private void cancelPairing() {
        net.execute(() -> {
            if (pairing != null) pairing.close();
            pairing = null;
        });
        main.post(this::connect);
    }

    // ---- typing ----

    private void showTextDialog() {
        if (!currentPaired()) {
            showStatus();
            return;
        }
        EditText text = new EditText(this);
        text.setInputType(InputType.TYPE_CLASS_TEXT);
        text.setSingleLine(true);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(R.string.text_title)
                .setView(padded(text))
                .setPositiveButton(R.string.text_enter, (di, w) -> sendText(text.getText().toString(), true))
                .setNeutralButton(R.string.text_send, (di, w) -> sendText(text.getText().toString(), false))
                .setNegativeButton(R.string.cancel, null)
                .create();
        showWithKeyboard(d, text);
    }

    private void sendText(String s, boolean enter) {
        if (s.isEmpty() && !enter) return;
        send(c -> {
            if (!s.isEmpty()) c.text(s);
            if (enter) c.key(KeyEvent.KEYCODE_ENTER);
        }, null);
    }

    // ---- helpers ----

    private interface TextResult {
        void accept(String s);
    }

    private void askText(String title, String initial, int inputType, TextResult result) {
        EditText e = new EditText(this);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setText(initial);
        e.setSelection(e.getText().length());
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(padded(e))
                .setPositiveButton(R.string.save, (di, w) -> {
                    String s = e.getText().toString().trim();
                    if (!s.isEmpty()) result.accept(s);
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        showWithKeyboard(d, e);
    }

    private void showWithKeyboard(AlertDialog d, EditText e) {
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        d.show();
        e.requestFocus();
    }

    private View padded(View v) {
        FrameLayout f = new FrameLayout(this);
        int p = dp(20);
        f.setPadding(p, dp(8), p, 0);
        f.addView(v);
        return f;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static String describe(Exception e) {
        String m = e.getMessage();
        return m != null ? m : e.getClass().getSimpleName();
    }
}
