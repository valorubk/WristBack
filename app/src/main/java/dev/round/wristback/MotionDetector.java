package dev.round.wristback;

/** Body axes in the watch's natural display orientation. Times are monotonic milliseconds.
 * No samples are retained after a sequence ends, only running projections and integrals. */
final class MotionDetector {
    enum Gesture { NONE, TURN, SHAKE, DOUBLE_SHAKE }
    enum Profile { CLASSIC, SINGLE, PAIR }
    static final int PAIR_MS = 440;
    private final Profile profile;
    private long firstShake = -1;
    private double firstX, firstY, firstZ;
    private final double turnAngle, shakePeak;
    private final int learnedSign;
    private long blockUntil, shakeBlocked;
    private long gyroTime = -1, accTime = -1;
    private double turnArea, crossArea, outward, maxRate, maxShake;
    private long turnBegan, turnChanged;
    private int direction, turns, firstDirection;
    private double gx, gy, gz, ax, ay, az;
    private long shakeBegan, shakeChanged;
    private double ux, uy, uz;
    private int shakes;
    private boolean pending;
    private long pendingAt;
    private double impulse;

    MotionDetector(int level, int sign) {
        this(level,sign,Profile.CLASSIC);
    }

    MotionDetector(int level, int sign, Profile profile) {
        this.profile = profile;
        turnAngle = Math.toRadians(level == 0 ? 46 : level == 2 ? 23 : 32);
        shakePeak = level == 0 ? 9.8 : level == 2 ? 4.2 : 6.4;
        learnedSign = Integer.signum(sign);
    }

    // Read-only telemetry. Completed gestures are recorded separately.
    int turnProgress() { return turns + (turnArea >= turnAngle ? 1 : 0); }
    int shakeProgress() { return shakes + (waiting() ? 2 : 0); }
    boolean waiting() { return firstShake >= 0; }
    boolean cooling(long now) { return now < blockUntil; }
    int lastTurnSign() { return firstDirection; }
    // Early hint only. Navigation still requires the complete two-stroke motion.
    boolean turnStarting() {
        return profile == Profile.CLASSIC && direction != 0 && turns == 0
                && (learnedSign == 0 || learnedSign == firstDirection)
                && maxRate >= 2.8 && turnArea >= Math.toRadians(7)
                && turnArea > crossArea * 1.32;
    }
    private void resetTurn() {
        turns = 0; direction = 0; turnArea = crossArea = 0;
    }
    private void resetShake() {
        shakes = 0; pending = false; impulse = 0;
    }
    private Gesture finish(Gesture action, long now) {
        firstShake = -1;
        resetShake(); resetTurn();
        blockUntil = now + 1350;
        return action;
    }

    Gesture gyro(long now, double x, double y, double z) {
        long dt = now - gyroTime;
        if (gyroTime < 0 || dt > 150 || dt < 0) {
            resetTurn(); gyroTime = now; return Gesture.NONE;
        }
        if (dt < 7) return Gesture.NONE;
        gyroTime = now;
        if (now < blockUntil) return Gesture.NONE;
        if (direction != 0 && (now - turnChanged > 510 || now - turnBegan > 820)) resetTurn();
        double roll = Math.abs(x);
        if (roll < 0.55) return Gesture.NONE;
        double cross = Math.hypot(y, z);
        int sign = x > 0 ? 1 : -1;
        if (sign != direction) {
            if (roll < 1.15) return Gesture.NONE;
            if (direction != 0 && (turns != 0 || turnArea < turnAngle || turnArea < crossArea * 1.20
                    || now - turnChanged < 50 || maxRate < 2.8)) resetTurn();
            if (direction == 0) {
                if (roll < cross) return Gesture.NONE;
                firstDirection = sign; turnBegan = now;
            } else {
                outward=turnArea;
                turns++;
            }
            turnChanged = now; direction = sign; turnArea = crossArea = maxRate = 0;
        }
        maxRate=Math.max(maxRate,roll);
        turnArea += roll * dt / 1000.0;
        crossArea += cross * dt / 1000.0;
        // Direction changes alone also happen when walking. Require real angular travel.
        if (turnArea > 2.95) { resetTurn(); return Gesture.NONE; }
        if (turnArea > 0.33 && turnArea > crossArea * 1.32) {
            shakeBlocked = now + 230; resetShake(); firstShake = -1;
        }
        // One outward stroke and one return stroke, both roll-dominant.
        // An opposite learned direction must not fall through as a shake.
        if (turns == 1 && turnArea >= Math.max(turnAngle * 0.8, outward * 0.60)
                && turnArea > crossArea * 1.1 && maxRate >= 2.3
                && now - turnChanged >= 40 && now - turnBegan >= 140) {
            if (profile == Profile.CLASSIC && (learnedSign == 0 || learnedSign == firstDirection))
                return finish(Gesture.TURN, now);
            resetTurn();
        }
        return Gesture.NONE;
    }

    Gesture accel(long now, double x, double y, double z) {
        long dt = now - accTime;
        if (accTime < 0 || dt > 150 || dt < 0) {
            accTime = now; gx = x; gy = y; gz = z; ax = ay = az = 0;
            firstShake = -1; resetShake(); return Gesture.NONE;
        }
        if (dt < 7) return Gesture.NONE;
        accTime = now;
        // Remove gravity, then damp isolated sensor spikes using real sample intervals.
        double slow = dt / (260.0 + dt), fast = dt / (16.0 + dt);
        gx += slow * (x-gx); gy += slow * (y-gy); gz += slow * (z-gz);
        ax += fast * (x-gx-ax); ay += fast * (y-gy-ay); az += fast * (z-gz-az);
        if (now < blockUntil || now < shakeBlocked) return Gesture.NONE;
        // Use sensor time, not a wall-clock callback. A stopped session cannot fire later.
        if (waiting() && now - firstShake > PAIR_MS) return finish(Gesture.SHAKE, now);
        if ((shakes != 0 || pending) && (now - shakeBegan > 400 || now - shakeChanged > 335))
            resetShake();
        double size = Math.sqrt(ax*ax + ay*ay + az*az);
        if (shakes == 0 && !pending) {
            if (size < shakePeak) return Gesture.NONE;
            // The braking pulse of the first shake cannot start a second cycle.
            if (waiting() && (now - firstShake < 60 ||
                    ax*firstX + ay*firstY + az*firstZ < size*0.50)) return Gesture.NONE;
            ux = ax/size; uy = ay/size; uz = az/size;
            shakeBegan = shakeChanged = now; maxShake=0;
        }
        // One quick shake produces a strong stroke and an opposing braking pulse.
        double along = (ax*ux + ay*uy + az*uz) * ((shakes & 1) == 0 ? 1 : -1);
        if (!pending) {
            if (shakes > 0 && now - shakeChanged < 60) return Gesture.NONE;
            if (along < shakePeak * 0.9 || along < size * 0.70) return Gesture.NONE;
            pending = true; pendingAt = now; impulse = 0;
        }
        if (along < shakePeak * 0.45 || now - pendingAt > 120) {
            pending = false; return Gesture.NONE;
        }
        maxShake=Math.max(maxShake,along);
        impulse += along * Math.min(dt, 30) / 1000.0;
        if (now - pendingAt >= 15 && impulse > shakePeak * 0.025) {
            shakes++; pending = false; shakeChanged = pendingAt;
            if (shakes == 2) {
                if (now - shakeBegan >= 85 && maxShake >= shakePeak * 1.55) {
                    if (profile != Profile.PAIR) return finish(Gesture.SHAKE, now);
                    if (waiting()) return finish(Gesture.DOUBLE_SHAKE, now);
                    firstShake = now;
                    firstX = ux; firstY = uy; firstZ = uz;
                }
                resetShake();
            }
        }
        return Gesture.NONE;
    }
}
