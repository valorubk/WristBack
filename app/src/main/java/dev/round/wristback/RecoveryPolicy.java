package dev.round.wristback;

import java.util.HashSet;
import java.util.Set;

import static dev.round.wristback.ServiceActivation.SERVICE;

/** Pure decisions for a foreground recovery. No access to settings or device state. */
final class RecoveryPolicy {
    enum Decision { CONNECTED, WAIT_FOR_BINDING, MANUAL, AUTO, FALLBACK, INVALID }

    private static final int MAX_LENGTH = 16_000;

    private RecoveryPolicy() {}

    static Decision decide(boolean connected, String raw, boolean granted, boolean optedIn,
                           boolean paused, boolean forceStopped) {
        if (connected) return Decision.CONNECTED;
        Set<String> services = parse(raw);
        if (services == null) return Decision.INVALID;
        if (services.contains(SERVICE)) return Decision.WAIT_FOR_BINDING;
        if (!fits(raw)) return Decision.INVALID;
        if (!granted) return Decision.FALLBACK;
        return optedIn && !paused && forceStopped ? Decision.AUTO : Decision.MANUAL;
    }

    static boolean listed(String raw) {
        Set<String> services = parse(raw);
        return services != null && services.contains(SERVICE);
    }

    /** Preserve the exact order and spelling of all existing entries. */
    static String append(String raw) {
        Set<String> services = parse(raw);
        if (services == null || services.contains(SERVICE) || !fits(raw)) return null;
        return raw == null || raw.isEmpty() ? SERVICE : raw + ":" + SERVICE;
    }

    /** Compare the original pre-write snapshot with the system readback. */
    static boolean sameAfter(String before, String after) {
        Set<String> expected = parse(before);
        return expected != null && fits(before) && expected.add(SERVICE)
                && expected.equals(parse(after));
    }

    private static boolean fits(String raw) {
        return raw == null || raw.length() + 1 + SERVICE.length() <= MAX_LENGTH;
    }

    /** Normalize only Android's package/.Class shorthand. Reject ambiguous entries and duplicates. */
    private static Set<String> parse(String raw) {
        Set<String> services = new HashSet<>();
        if (raw == null || raw.isEmpty()) return services;
        if (raw.length() > MAX_LENGTH) return null;
        for (String entry : raw.split(":", -1)) {
            int slash = entry.indexOf('/');
            if (slash <= 0) return null;
            String pkg = entry.substring(0, slash);
            String name = entry.substring(slash + 1);
            int start = name.startsWith(".") ? 1 : 0;
            if (!validName(pkg, 0, false) || !validName(name, start, true)) return null;
            if (name.startsWith(pkg + ".")) name = name.substring(pkg.length());
            if (!services.add(pkg + "/" + name)) return null;
        }
        return services;
    }

    // Scan linearly even for an unusually long or malformed sequence of dotted segments.
    private static boolean validName(String name, int start, boolean className) {
        boolean first = true;
        for (int i = start; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '.') {
                if (first) return false;
                first = true;
                continue;
            }
            boolean letter = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
            boolean classSymbol = className && (c == '$' || c == '_');
            boolean suffix = !first && (c == '_' || (c >= '0' && c <= '9'));
            if (!(letter || classSymbol || suffix)) return false;
            first = false;
        }
        return !first;
    }
}
