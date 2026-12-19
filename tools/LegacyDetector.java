package dev.round.wristback;

/** Frozen two-cycle replay for 1.1 and 1.2 only. Body axes in the watch's natural display orientation. Times are monotonic milliseconds.
 * No samples are retained after a sequence ends, only running projections and integrals. */
final class LegacyDetector {
    enum Action { NONE, BACK, HOME }
    private final double turnAngle, shakePeak;
    private final int learnedSign;
    private long blockUntil, shakeBlocked;
    private long gyroTime = -1, accTime = -1;
    private double turnArea, crossArea;
    private long turnBegan, turnChanged;
    private int direction, turns, firstDirection;
    private double gx, gy, gz, ax, ay, az;
    private long shakeBegan, shakeChanged;
    private double ux, uy, uz;
    private int shakes;
    private boolean pending;
    private long pendingAt;
    private double impulse;

    LegacyDetector(int level, int sign) {
        turnAngle = Math.toRadians(level == 0 ? 46 : level == 2 ? 23 : 32);
        shakePeak = level == 0 ? 9.8 : level == 2 ? 4.2 : 6.4;
        learnedSign = Integer.signum(sign);
    }

    // Read-only telemetry. Completed gestures are recorded separately.
    int turnProgress() { return turns + (turnArea >= turnAngle ? 1 : 0); }
    int shakeProgress() { return shakes; }
    boolean cooling(long now) { return now < blockUntil; }
    int lastTurnSign() { return firstDirection; }
    private void resetTurn() {
        turns = 0; direction = 0; turnArea = crossArea = 0;
    }
    private void resetShake() {
        shakes = 0; pending = false; impulse = 0;
    }
    private Action finish(Action action, long now) {
        resetShake(); resetTurn();
        blockUntil = now + 1350;
        return action;
    }

    Action gyro(long now, double x, double y, double z) {
        long dt = now - gyroTime;
        if (gyroTime < 0 || dt > 150 || dt < 0) {
            resetTurn(); gyroTime = now; return Action.NONE;
        }
        if (dt < 7) return Action.NONE;
        gyroTime = now;
        if (now < blockUntil) return Action.NONE;
        if (direction != 0 && (now - turnChanged > 510 || now - turnBegan > 1550)) resetTurn();
        double roll = Math.abs(x);
        if (roll < 0.55) return Action.NONE;
        double cross = Math.hypot(y, z);
        int sign = x > 0 ? 1 : -1;
        if (sign != direction) {
            if (roll < 1.15) return Action.NONE;
            if (direction != 0 && (turnArea < turnAngle || turnArea < crossArea * 1.05
                    || now - turnChanged < 50)) resetTurn();
            if (direction == 0) {
                if (roll < cross || (learnedSign != 0 && learnedSign != sign)) return Action.NONE;
                firstDirection = sign; turnBegan = now;
            } else {
                turns++;
            }
            turnChanged = now; direction = sign; turnArea = crossArea = 0;
        }
        turnArea += roll * dt / 1000.0;
        crossArea += cross * dt / 1000.0;
        // Direction changes alone also happen when walking. Require real angular travel.
        if (turnArea > 2.95) { resetTurn(); return Action.NONE; }
        if (turnArea > 0.26 && turnArea > crossArea * 1.1) {
            shakeBlocked = now + 230; resetShake();
        }
        if (turns == 3 && turnArea >= turnAngle * 0.8 && turnArea > crossArea
                && now - turnChanged >= 45 && now - turnBegan >= 290)
            return finish(Action.BACK, now);
        return Action.NONE;
    }

    Action accel(long now, double x, double y, double z) {
        long dt = now - accTime;
        if (accTime < 0 || dt > 150 || dt < 0) {
            accTime = now; gx = x; gy = y; gz = z; ax = ay = az = 0;
            resetShake(); return Action.NONE;
        }
        if (dt < 7) return Action.NONE;
        accTime = now;
        // Remove gravity, then damp isolated sensor spikes using real sample intervals.
        double slow = dt / (260.0 + dt), fast = dt / (16.0 + dt);
        gx += slow * (x-gx); gy += slow * (y-gy); gz += slow * (z-gz);
        ax += fast * (x-gx-ax); ay += fast * (y-gy-ay); az += fast * (z-gz-az);
        if (now < blockUntil || now < shakeBlocked) return Action.NONE;
        if ((shakes != 0 || pending) && (now - shakeBegan > 1200 || now - shakeChanged > 405))
            resetShake();
        double size = Math.sqrt(ax*ax + ay*ay + az*az);
        if (shakes == 0 && !pending) {
            if (size < shakePeak) return Action.NONE;
            ux = ax/size; uy = ay/size; uz = az/size;
            shakeBegan = shakeChanged = now;
        }
        // Alternating impulses along a common axis, with two distinct reversals.
        double along = (ax*ux + ay*uy + az*uz) * ((shakes & 1) == 0 ? 1 : -1);
        if (!pending) {
            if (shakes > 0 && now - shakeChanged < 60) return Action.NONE;
            if (along < shakePeak * 0.9 || along < size * 0.70) return Action.NONE;
            pending = true; pendingAt = now; impulse = 0;
        }
        if (along < shakePeak * 0.45 || now - pendingAt > 120) {
            pending = false; return Action.NONE;
        }
        impulse += along * Math.min(dt, 30) / 1000.0;
        if (now - pendingAt >= 15 && impulse > shakePeak * 0.025) {
            shakes++; pending = false; shakeChanged = pendingAt;
            if (shakes == 4) {
                if (now - shakeBegan >= 255) return finish(Action.HOME, now);
                resetShake();
            }
        }
        return Action.NONE;
    }
}
