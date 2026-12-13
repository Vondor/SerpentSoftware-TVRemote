package de.serpentsoftware.tvremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * Finds TVs on the Wi-Fi over mDNS. Android TV announces the remote service as _androidtvremote2._tcp,
 * but not every TV does (the WiMiUS G2 projector on Google TV 14 has the port open and stays silent),
 * so Chromecast devices (_googlecast._tcp) are reported too, marked castOnly: the caller checks that
 * their remote port answers. Results arrive on the main thread.
 */
final class Discovery {
    interface Callback {
        void onFound(String name, String host, boolean castOnly);
    }

    private static final String REMOTE = "_androidtvremote2._tcp.", CAST = "_googlecast._tcp.";
    private final NsdManager nsd;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<NsdServiceInfo> pending = new ArrayDeque<>();
    private final List<NsdManager.DiscoveryListener> listeners = new ArrayList<>();
    private boolean resolving;
    private Callback callback;

    Discovery(Context context) {
        nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
    }

    void start(Callback cb) {
        stop();
        callback = cb;
        for (String type : new String[] {REMOTE, CAST}) {
            NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
                @Override public void onStartDiscoveryFailed(String t, int error) { }
                @Override public void onStopDiscoveryFailed(String t, int error) { }
                @Override public void onDiscoveryStarted(String t) { }
                @Override public void onDiscoveryStopped(String t) { }
                @Override public void onServiceLost(NsdServiceInfo info) { }

                @Override
                public void onServiceFound(NsdServiceInfo info) {
                    main.post(() -> {
                        if (callback == null) return;
                        pending.add(info);
                        resolveNext();
                    });
                }
            };
            listeners.add(l);
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l);
            } catch (RuntimeException ignored) {
                // A failed start is reported to onStartDiscoveryFailed or thrown; the other type still runs.
            }
        }
    }

    // NsdManager resolves one service at a time on older Android versions.
    @SuppressWarnings("deprecation")
    private void resolveNext() {
        if (resolving || pending.isEmpty()) return;
        resolving = true;
        nsd.resolveService(pending.poll(), new NsdManager.ResolveListener() {
            @Override
            public void onResolveFailed(NsdServiceInfo info, int error) {
                main.post(() -> { resolving = false; resolveNext(); });
            }

            @Override
            public void onServiceResolved(NsdServiceInfo info) {
                InetAddress addr = info.getHost();
                boolean cast = info.getServiceType() != null && info.getServiceType().contains("_googlecast");
                String name = cast ? castName(info) : info.getServiceName();
                main.post(() -> {
                    resolving = false;
                    if (addr != null && callback != null) callback.onFound(name, addr.getHostAddress(), cast);
                    resolveNext();
                });
            }
        });
    }

    /** A Cast device's service name is an id like "G2-16b0a06c…"; its friendly name is in the TXT record "fn". */
    private static String castName(NsdServiceInfo info) {
        Map<String, byte[]> txt = info.getAttributes();
        byte[] fn = txt != null ? txt.get("fn") : null;
        return fn != null && fn.length > 0 ? new String(fn, StandardCharsets.UTF_8) : info.getServiceName();
    }

    void stop() {
        for (NsdManager.DiscoveryListener l : listeners) {
            try { nsd.stopServiceDiscovery(l); } catch (IllegalArgumentException ignored) { }
        }
        listeners.clear();
        pending.clear();
        callback = null;
    }
}
