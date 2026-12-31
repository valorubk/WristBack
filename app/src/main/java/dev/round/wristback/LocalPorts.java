package dev.round.wristback;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayDeque;

/** Local Android service announcements only. Never connect to an advertised address. */
@SuppressWarnings("deprecation")
final class LocalPorts implements AutoCloseable {
    static final String PAIR = "_adb-tls-pairing._tcp";
    static final String CONNECT = "_adb-tls-connect._tcp";
    interface Listener { void onPort(boolean pairing, int port); }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<NsdServiceInfo> pending = new ArrayDeque<>();
    private final NsdManager manager;
    private final Listener listener;
    private final NsdManager.DiscoveryListener[] searches = new NsdManager.DiscoveryListener[2];
    private boolean busy, closed;

    LocalPorts(Context context, Listener listener) {
        manager = context.getSystemService(NsdManager.class);
        this.listener = listener;
    }

    static int port(String digits) {
        if (!digits.matches("[0-9]{4,5}")) return 0;
        int port = Integer.parseInt(digits);
        return port >= 1024 && port < 65536 ? port : 0;
    }

    static boolean local(InetAddress addr) {
        if (addr == null || addr.isAnyLocalAddress() || addr.isMulticastAddress()) return false;
        try {
            return addr.isLoopbackAddress() || NetworkInterface.getByInetAddress(addr) != null;
        } catch (Exception ignored) { return false; }
    }

    void start(int duration, boolean includePairing) {
        if (includePairing) search(PAIR, 0);
        search(CONNECT, 1);
        main.postDelayed(this::close, duration);
    }

    private void search(String type, int index) {
        searches[index] = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String t) {}
            @Override public void onDiscoveryStopped(String t) {}
            @Override public void onStartDiscoveryFailed(String t, int code) {}
            @Override public void onStopDiscoveryFailed(String t, int code) {}
            @Override public void onServiceLost(NsdServiceInfo item) {}
            @Override public void onServiceFound(NsdServiceInfo item) {
                main.post(() -> {
                    if (closed || pending.size() >= 10) return;
                    pending.add(item);
                    resolve();
                });
            }
        };
        try { manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, searches[index]); }
        catch (RuntimeException ignored) { searches[index] = null; }
    }

    private void resolve() {
        if (closed || busy || pending.isEmpty()) return;
        NsdServiceInfo item = pending.remove();
        busy = true;
        try {
            manager.resolveService(item, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo info, int error) {
                    main.post(() -> { busy = false; resolve(); });
                }
                @Override public void onServiceResolved(NsdServiceInfo info) {
                    int result = local(info.getHost()) ? port(String.valueOf(info.getPort())) : 0;
                    main.post(() -> {
                        busy = false;
                        if (closed) return;
                        if (result != 0) listener.onPort(item.getServiceType().contains(PAIR), result);
                        resolve();
                    });
                }
            });
        } catch (RuntimeException e) {
            busy = false;
            main.postDelayed(this::resolve, 400);
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        pending.clear();
        main.removeCallbacksAndMessages(null);
        for (var s : searches) if (s != null) {
            try { manager.stopServiceDiscovery(s); } catch (RuntimeException ignored) {}
        }
    }
}
