package dev.round.wristback;

import static dev.round.wristback.MotionDetector.Gesture.*;
import static dev.round.wristback.MotionDetector.Profile.*;
import static dev.round.wristback.Policy.Gate.*;
import static org.junit.Assert.*;

import org.junit.Test;

public class TurnGuardTest {
    @Test public void disabledInvalidOrRepeatedHoldIsRejected() {
        assertEquals(900, TurnGuard.DEFAULT_MS);
        for (int ms : new int[]{-1, 0, 1, 800, 1201, Integer.MAX_VALUE})
            assertFalse(TurnGuard.canBegin(2000, 0, ms));
        for (int ms : new int[]{600, 900, 1200}) {
            assertFalse(TurnGuard.canBegin(1999, 2000, ms));
            assertTrue(TurnGuard.canBegin(2000, 2000, ms));
        }
    }

    @Test public void onlyAnAcceptedTurnMayKeepTheRemainderOnTheWatchFace() {
        assertTrue(TurnGuard.keepConfirmed(READY));
        assertTrue(TurnGuard.keepConfirmed(WATCH_FACE));
        for (Policy.Gate gate : new Policy.Gate[]{OFF, PAUSED, EXCLUDED, SELF, UNKNOWN})
            assertFalse(TurnGuard.keepConfirmed(gate));
    }

    @Test public void earlyHintIsSeparateFromNavigationAndStopsOnReturn() {
        var d = new MotionDetector(1, 0, CLASSIC);
        d.gyro(0, 0, 0, 0);
        assertEquals(NONE, d.gyro(20, 5, 0, 0));
        assertFalse(d.turnStarting());
        for (int i = 2; i <= 8; i++) {
            assertEquals(NONE, d.gyro(i * 20, 5, 0, 0));
            assertTrue(d.turnStarting());
        }
        assertEquals(NONE, d.gyro(180, -5, 0, 0));
        assertFalse(d.turnStarting());
        int count = 0;
        for (int i = 10; i <= 30; i++) {
            if (d.gyro(i * 20, i > 16 ? 5 : -5, 0, 0) == TURN) count++;
            assertFalse(d.turnStarting());
        }
        assertEquals(1, count);
    }

    @Test public void bothShakeProfilesIgnoreTheStartOfATurn() {
        for (var profile : new MotionDetector.Profile[]{SINGLE, PAIR}) {
            var d = new MotionDetector(1, 0, profile);
            for (int t = 0; t < 400; t += 20) {
                assertEquals(NONE, d.gyro(t, t < 200 ? 6 : -6, 0, 0));
                assertFalse(d.turnStarting());
            }
        }
    }

    @Test public void learnedDirectionAndSamplingGapApplyToTheHint() {
        for (int sign : new int[]{-1, 1}) {
            var d = new MotionDetector(1, sign);
            for (int t = 0; t <= 160; t += 20) {
                d.gyro(t, -sign * 6, 0, 0);
                assertFalse(d.turnStarting());
            }
            d.gyro(400, 0, 0, 0);
            d.gyro(420, sign * 8, 0, 0);
            assertTrue(d.turnStarting());
            d.gyro(650, 0, 0, 0);
            assertFalse(d.turnStarting());
        }
    }

    @Test public void lowSpeedOrOffAxisMotionCannotStartAHold() {
        for (double[] pair : new double[][]{{2.5, 0}, {6, 5}, {3, 6}}) {
            var d = new MotionDetector(1, 0);
            for (int t = 0; t <= 300; t += 20) {
                d.gyro(t, pair[0], pair[1], 0);
                assertFalse(d.turnStarting());
            }
        }
    }
}
