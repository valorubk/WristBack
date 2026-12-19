package dev.round.wristback;

import android.os.PowerManager;
import android.os.SystemClock;

/** Short, non-renewable window for the existing soft-sleep path. Never wake a dark screen.
 * The accessibility service has no foreground activity/window to attach KEEP_SCREEN_ON to. */
@SuppressWarnings("deprecation")
final class TurnGuard {
    static final int DEFAULT_MS = 900;
    private final PowerManager power;
    private final Journal journal;
    private PowerManager.WakeLock pending, confirmed;
    private long endAt, retryAt;

    TurnGuard(PowerManager power, Journal journal) {
        this.power = power;
        this.journal = journal;
    }

    static boolean validDuration(int ms) {
        return ms == 600 || ms == DEFAULT_MS || ms == 1200;
    }

    static boolean canBegin(long now, long retryAt, int duration) {
        return now >= retryAt && validDuration(duration);
    }

    void begin(int duration) {
        long now = SystemClock.elapsedRealtime();
        if (!canBegin(now, retryAt, duration) || !power.isInteractive()) return;
        retryAt = now + Math.max(1500, duration + 600);
        pending = acquire(pending, false, duration);
        if (pending != null) {
            endAt = now + duration;
            journal.state("HOLD,BEGIN," + duration);
        }
    }

    // If Android accepted the turn, resume normal idle timing on release. An incomplete
    // motion leaves the original soft-sleep request intact. Both share one deadline.
    void confirm() {
        long remaining = endAt - SystemClock.elapsedRealtime();
        if (remaining <= 0 || pending == null || !pending.isHeld() || !power.isInteractive()) return;
        confirmed = acquire(confirmed, true, remaining);
        if (confirmed != null) {
            release(pending);
            journal.state("HOLD,CONFIRM," + remaining);
        }
    }

    static boolean keepConfirmed(Policy.Gate next) {
        return next == Policy.Gate.READY || next == Policy.Gate.WATCH_FACE;
    }

    void onGate(Policy.Gate next, boolean changed) {
        if (next != Policy.Gate.READY || changed) release(pending);
        // Reaching the watch face is the expected result of HOME.
        if (!keepConfirmed(next)) release(confirmed);
    }

    void cancel() {
        release(pending);
        release(confirmed);
        endAt = 0;
    }

    private PowerManager.WakeLock acquire(PowerManager.WakeLock lock, boolean success, long ms) {
        try {
            if (lock == null) {
                int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK;
                if (success) flags |= PowerManager.ON_AFTER_RELEASE;
                lock = power.newWakeLock(flags, success ? "WristBack:TurnDone" : "WristBack:TurnStart");
                lock.setReferenceCounted(false);
            }
            lock.acquire(ms);
            return lock;
        } catch (SecurityException | IllegalArgumentException denied) {
            journal.state("HOLD,DENIED");
            return null;
        }
    }

    private void release(PowerManager.WakeLock lock) {
        if (lock != null && lock.isHeld()) lock.release();
    }
}
