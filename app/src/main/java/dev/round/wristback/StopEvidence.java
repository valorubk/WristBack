package dev.round.wristback;

/** The fallback can only match the immediately preceding main process that actually bound. */
final class StopEvidence {
    private StopEvidence() {}
    record Bound(int pid, int boot, int version, long since) {}
    record Exit(int pid, boolean requested, String description, long time) {}
    static boolean corroborates(Bound previous, Exit lastMain, int boot, int version, long now) {
        if (previous == null || lastMain == null || boot < 0 || previous.boot != boot
                || previous.version != version || previous.pid <= 0 || previous.pid != lastMain.pid
                || previous.since <= 0 || lastMain.time < previous.since || lastMain.time > now
                || !lastMain.requested || lastMain.description == null) return false;
        // Optional Android 15 diagnostic label, not a stable API. Unknown labels fail closed.
        return lastMain.description.equals("[FORCE STOP]") ||
                lastMain.description.startsWith("[FORCE STOP] ");
    }
}
