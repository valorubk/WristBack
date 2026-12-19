package dev.round.wristback;

import java.util.Set;

final class Policy {
    enum Gate { READY, OFF, PAUSED, EXCLUDED, WATCH_FACE, SELF, UNKNOWN }
    // Never use a preceding app's permission to finish a gesture in another app.
    static Gate gate(String pkg, String self, boolean interactive, boolean locked,
                     boolean paused, Set<String> excluded) {
        if (!interactive || locked) return Gate.OFF;
        if (paused) return Gate.PAUSED;
        if (pkg == null || pkg.isEmpty()) return Gate.UNKNOWN;
        if (self.equals(pkg)) return Gate.SELF;
        if (excluded.contains(pkg)) return Gate.EXCLUDED;
        if ("com.xiaomi.miwear.home".equals(pkg)) return Gate.WATCH_FACE;
        return Gate.READY;
    }
}
