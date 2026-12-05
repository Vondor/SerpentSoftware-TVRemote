package de.vondor.tvremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Finds TVs on the Wi-Fi: Android TV and Google TV announce the remote service as
 * _androidtvremote2._tcp over mDNS. Results arrive on the main thread.
 */
final class Discovery {
    interface Callback {
        void onFound(String name, String host);
    }

    private static final String TYPE = "_androidtvremote2._tcp.";
    private final NsdManager nsd;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<NsdServiceInfo> pending = new ArrayDeque<>();
    private boolean resolving;
    private NsdManager.DiscoveryListener listener;
    private Callback callback;

    Discovery(Context context) {
        nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
    }

    void start(Callback cb) {
        stop();
        callback = cb;
        listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String type, int error) { }
            @Override public void onStopDiscoveryFailed(String type, int error) { }
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onServiceLost(NsdServiceInfo info) { }

            @Override
            public void onServiceFound(NsdServiceInfo info) {
                main.post(() -> {
                    pending.add(info);
                    resolveNext();
                });
            }
        };
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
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
                main.post(() -> {
                    resolving = false;
                    if (addr != null && callback != null) callback.onFound(info.getServiceName(), addr.getHostAddress());
                    resolveNext();
                });
            }
        });
    }

    void stop() {
        if (listener != null) {
            try { nsd.stopServiceDiscovery(listener); } catch (IllegalArgumentException ignored) { }
            listener = null;
        }
        pending.clear();
        callback = null;
    }
}
