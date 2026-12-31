package dev.round.wristback;

import org.junit.Test;

import static dev.round.wristback.RecoveryPolicy.Decision.*;
import static org.junit.Assert.*;

public class RecoveryPolicyTest {
    private static final String SELF = "dev.round.wristback/.WristService";
    private static final String FULL = "dev.round.wristback/dev.round.wristback.WristService";
    private static final String OTHER = "first.app/.Active:second/second.Demo$Sub";

    @Test public void onlyConfirmedForceStopWithExplicitConsentMayAutoRecover() {
        for (int bits = 0; bits < 16; bits++) {
            boolean granted = (bits & 1) != 0;
            boolean optedIn = (bits & 2) != 0;
            boolean paused = (bits & 4) != 0;
            boolean stopped = (bits & 8) != 0;
            // Only (stopped, not paused, opted in, granted) allows automatic recovery.
            var expected = !granted ? FALLBACK : bits == 0b1011 ? AUTO : MANUAL;
            for (String raw : new String[]{null, "", OTHER}) {
                assertEquals(expected, RecoveryPolicy.decide(false, raw, granted, optedIn, paused, stopped));
            }
            for (String raw : new String[]{SELF, OTHER + ":" + FULL}) {
                assertEquals(WAIT_FOR_BINDING,
                        RecoveryPolicy.decide(false, raw, granted, optedIn, paused, stopped));
            }
            assertEquals(INVALID, RecoveryPolicy.decide(false, "null", granted, optedIn, paused, stopped));
            for (String raw : new String[]{null, SELF, OTHER, "null"}) {
                assertEquals(CONNECTED, RecoveryPolicy.decide(true, raw, granted, optedIn, paused, stopped));
            }
        }
    }

    @Test public void appendAddsOnlyTheFixedComponentAndPreservesOriginalSpelling() {
        for (String raw : new String[]{null, ""}) {
            assertFalse(RecoveryPolicy.listed(raw));
            assertEquals(SELF, RecoveryPolicy.append(raw));
            assertTrue(RecoveryPolicy.sameAfter(raw, FULL));
        }
        for (String raw : new String[]{OTHER, "android/.Reader", "vendor_2.tool/.Outer$1",
                "dev.round.wristback/.WristServiceExtra", "other/dev.round.wristback.WristService",
                "dev.round.wristback.test/.WristService", "dev.round.wristback/.wristservice"}) {
            assertFalse(raw, RecoveryPolicy.listed(raw));
            assertEquals(raw + ":" + SELF, RecoveryPolicy.append(raw));
            assertTrue(RecoveryPolicy.sameAfter(raw, raw + ":" + SELF));
        }
    }

    @Test public void alreadyListedRequiresWaitingInsteadOfRewriting() {
        for (String raw : new String[]{SELF, FULL, SELF + ":" + OTHER, OTHER + ":" + FULL,
                "a/.Alpha:" + FULL + ":b/.Beta"}) {
            assertTrue(raw, RecoveryPolicy.listed(raw));
            assertNull(RecoveryPolicy.append(raw));
            assertFalse(RecoveryPolicy.sameAfter(raw, raw));
        }
    }

    @Test public void malformedOrDuplicateComponentsBlockAnyChange() {
        for (String bad : new String[]{"null", " ", ":", ":a/.X", "a/.X:", "a/.X::b/.Y",
                "a", "/.X", "a/", "a/.", "a//.X", "a/.X/Y", ".a/.X", "a./.X", "a..b/.X",
                "a/.X.", "a/..X", "a/.X..Y", "a/3Bad", "7bad/.X", "a/.X\n", "a/.X\r",
                "a/.X ", "a/.X\t", "a/.X\u0000", "a/.X;bad", "a/.X:?", "a/.X:a/.X",
                "a/.X:a/a.X", SELF + ":" + FULL, FULL + ":broken"}) {
            assertEquals(bad, INVALID, RecoveryPolicy.decide(false, bad, true, true, false, true));
            assertNull(bad, RecoveryPolicy.append(bad));
            assertFalse(bad, RecoveryPolicy.listed(bad));
            assertFalse(bad, RecoveryPolicy.sameAfter(bad, SELF));
            assertFalse(bad, RecoveryPolicy.sameAfter(null, bad));
        }
    }

    @Test public void compareReadbackAsComponentsWithoutHidingLostOrConcurrentChanges() {
        String reordered = "second/.Demo$Sub:" + FULL + ":first.app/first.app.Active";
        assertTrue(RecoveryPolicy.sameAfter(OTHER, reordered));
        for (String after : new String[]{null, "", SELF, OTHER, "first.app/.Active:" + SELF,
                reordered + ":new/.Service", reordered + ":" + SELF, reordered + ":first.app/.Active",
                reordered.replace("Active", "Another"), reordered.replace("second/", "other/")}) {
            assertFalse(after, RecoveryPolicy.sameAfter(OTHER, after));
        }
    }

    @Test public void lengthLimitIncludesTheNewEntryAndSeparator() {
        String prefix = "sample/.";
        String exact = prefix + "x".repeat(16_000 - prefix.length() - 1 - SELF.length());
        String result = RecoveryPolicy.append(exact);
        assertEquals(16_000, result.length());
        assertTrue(RecoveryPolicy.sameAfter(exact, result));
        assertEquals(WAIT_FOR_BINDING, RecoveryPolicy.decide(false, result, true, true, false, true));
        for (String tooLong : new String[]{exact + "x", result + "x", "a/." + "a.".repeat(8_000)}) {
            assertNull(RecoveryPolicy.append(tooLong));
            assertEquals(INVALID, RecoveryPolicy.decide(false, tooLong, true, true, false, true));
        }
    }
}
