package dev.round.wristback;

import java.util.Objects;

/** Exactly one foreground transaction. Never replace a changed list or retry a failed write. */
final class RecoveryFlow {
    static final long TIMEOUT_MS = 8000;
    enum Result { IDLE, WAITING, CONNECTED, BLOCKED, CHANGED, DENIED, TIMEOUT, CANCELLED }
    record State(String raw, boolean connected, boolean granted, boolean optedIn,
                 boolean paused, boolean afterStop) {
        RecoveryPolicy.Decision decision() {
            return RecoveryPolicy.decide(connected, raw, granted, optedIn, paused, afterStop);
        }
    }
    interface Device {
        State read(); // null means no reliable snapshot, distinct from a readable empty list.
        boolean addService(String next);
        boolean foreground();
        long elapsed();
    }
    private final Device device;
    private Result result = Result.IDLE;
    private long start;
    private boolean submitted;
    RecoveryFlow(Device device) { this.device = device; }
    Result result() { return result; }
    boolean submitted() { return submitted; }
    private boolean allowed(State state, boolean manual) {
        if (state == null) return false;
        return state.decision() == RecoveryPolicy.Decision.AUTO ||
                (manual && state.decision() == RecoveryPolicy.Decision.MANUAL);
    }
    Result begin(State initial, boolean manual) {
        if (result != Result.IDLE) return result;
        result = Result.BLOCKED;
        if (initial == null || !device.foreground()) return result;
        if (initial.connected()) return result = Result.CONNECTED;
        start = device.elapsed();
        if (initial.decision() == RecoveryPolicy.Decision.WAIT_FOR_BINDING)
            return result = Result.WAITING;
        if (!allowed(initial, manual)) return result;
        String next = RecoveryPolicy.append(initial.raw());
        if (next == null) return result;
        try {
            State latest = device.read();
            if (latest != null && latest.connected()) return result = Result.CONNECTED;
            if (latest == null || !Objects.equals(initial.raw(), latest.raw()))
                return result = Result.CHANGED;
            if (!allowed(latest, manual) || !device.foreground()) return result;
            if (device.elapsed() - start >= TIMEOUT_MS) return result = Result.TIMEOUT;
            submitted = true;
            if (!device.addService(next)) return result = Result.DENIED;
            State after = device.read();
            if (after == null || !RecoveryPolicy.sameAfter(initial.raw(), after.raw()))
                return result = Result.CHANGED;
            result = Result.WAITING;
            return poll(after.connected());
        } catch (RuntimeException unavailable) {
            return result = Result.DENIED;
        }
    }
    Result poll(boolean bound) {
        if (result == Result.WAITING) {
            if (!device.foreground()) cancel();
            else if (device.elapsed() - start >= TIMEOUT_MS) result = Result.TIMEOUT;
            else if (bound) result = Result.CONNECTED;
        }
        return result;
    }
    void cancel() {
        if (result == Result.WAITING || result == Result.IDLE) result = Result.CANCELLED;
    }
}
