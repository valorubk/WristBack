package dev.round.wristback;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

/** No window queries, content retrieval, key filtering, external commands or network. */
public final class WristService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener, DisplayManager.DisplayListener {
    private static final String TAG = "WristBack";
    static WristService current;
    private static boolean ownWindow;
    private Options options;
    private Journal journal;
    private String foreground;
    private Policy.Gate gate;
    private PowerManager power;
    private DisplayManager displays;
    private KeyguardManager keyguard;
    private MotionInput input;
    private TurnGuard turnGuard;
    private long notBefore;
    private boolean registered;
    private RecentApp recent;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean scheduled;
    private final Runnable checkFront = () -> {
        scheduled = false;
        refresh(false);
    };

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                turnGuard.cancel();
                input.stop();
                cancelCheck();
                if(gate!=Policy.Gate.OFF)journal.state("GATE,OFF");
                gate = Policy.Gate.OFF;
            } else refresh(false);
        }
    };

    static void ownWindow(boolean visible) {
        ownWindow = visible;
        if (current != null) current.refresh(false);
    }

    @Override protected void onServiceConnected() {
        if (registered) return;
        power = getSystemService(PowerManager.class);
        displays = getSystemService(DisplayManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        options = new Options(this);
        recent = new RecentApp(this);
        journal=new Journal(this);
        turnGuard = new TurnGuard(power, journal);
        input = new MotionInput(this, "GLOBAL", this::perform, this::beginTurn);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, filter);
        displays.registerDisplayListener(this, null);
        options.prefs.registerOnSharedPreferenceChangeListener(this);
        registered = true;
        current = this;
        ServiceRecovery.bound(this);
        refresh(true);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!registered || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence owner = event.getPackageName();
        String next = owner == null ? null : owner.toString();
        boolean changed = !java.util.Objects.equals(next, foreground);
        foreground = next;
        refresh(changed);
    }
    private Policy.Gate allowed() {
        Display display = displays.getDisplay(Display.DEFAULT_DISPLAY);
        boolean on = power.isInteractive() && display != null && display.getState() == Display.STATE_ON;
        boolean paused = options.paused();
        return Policy.gate(ownWindow ? getPackageName() : foreground, getPackageName(), on,
                keyguard.isDeviceLocked(), paused, options.excluded());
    }
    private void cancelCheck() {
        main.removeCallbacks(checkFront);
        scheduled = false;
    }
    private boolean shouldCheck(Policy.Gate next) {
        return next!=Policy.Gate.OFF && next!=Policy.Gate.PAUSED && !ownWindow && RecentApp.granted(this);
    }
    private boolean reconcile() {
        String next = recent.changed();
        if (next == null || next.equals(foreground)) return false;
        foreground = next;
        return true;
    }
    private void refresh(boolean reset) {
        if (!registered) return;
        Policy.Gate next = allowed();
        if (shouldCheck(next)) {
            if (reconcile()) {
                reset = true;
                next = allowed();
            }
            if (!scheduled) {
                scheduled = true;
                main.postDelayed(checkFront, 750);
            }
        } else cancelCheck();
        if (next != gate) {
            Log.i(TAG, "state=" + next);
            journal.state("GATE,"+next.name());
        }
        turnGuard.onGate(next, reset);
        gate = next;
        if (gate != Policy.Gate.READY) {
            input.stop();
        } else if (reset || !input.active()) {
            input.start(options.level(), options.sign(), options.profile());
            Log.i(TAG, "listening gyro=" + input.hasGyro + " accel=" + input.hasAccel);
        }
    }
    private void beginTurn() {
        if (!registered || !options.enabled(MotionDetector.Gesture.TURN)
                || options.holdMillis()==0 || SystemClock.elapsedRealtime()<notBefore
                || allowed()!=Policy.Gate.READY) return;
        if (RecentApp.granted(this) && reconcile()) {
            refresh(true);
            return;
        }
        turnGuard.begin(options.holdMillis());
    }
    private String perform(MotionDetector.Gesture action, int sign) {
        if (allowed() != Policy.Gate.READY) { refresh(false); return "BLOCKED"; }
        // Drop a partial gesture that crossed an app change, even between polling ticks.
        if (RecentApp.granted(this) && reconcile()) { refresh(true); return "SWITCH"; }
        if (!options.enabled(action)) return "DISABLED";
        long now = SystemClock.elapsedRealtime();
        if (now < notBefore) return "COOLDOWN";
        notBefore = now + 1500;
        Binding destination=options.binding(action);
        boolean ok = performGlobalAction(destination==Binding.BACK ? GLOBAL_ACTION_BACK : GLOBAL_ACTION_HOME);
        if (ok && action==MotionDetector.Gesture.TURN) turnGuard.confirm();
        else turnGuard.cancel();
        Log.i(TAG, "gesture=" + action + " navigation=" + destination + " accepted=" + ok);
        if (ok && options.on(Options.FEEDBACK)) MotionInput.pulse(this);
        return ok?"ACCEPTED":"REJECTED";
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) { refresh(true); }
    @Override public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY) refresh(false); }
    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {}
    @Override public void onInterrupt() { if (turnGuard!=null) turnGuard.cancel(); }
    private void detach() {
        if (!registered) return;
        registered = false;
        turnGuard.cancel();
        cancelCheck();
        input.stop();
        displays.unregisterDisplayListener(this);
        unregisterReceiver(screen);
        options.prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (current == this) current = null;
        foreground = null; gate = null;
    }
    @Override public boolean onUnbind(Intent intent) { ServiceRecovery.unbound(this); detach(); return super.onUnbind(intent); }
    @Override public void onDestroy() { detach(); super.onDestroy(); }
}
