package dev.round.wristback;

import static dev.round.wristback.Binding.*;
import static org.junit.Assert.*;
import org.junit.Test;
import static dev.round.wristback.MotionDetector.Profile.*;

public class BindingTest {
    @Test public void noWaitingForUnboundDisabledOrEquivalentDouble() {
        for(Binding single:Binding.values()){
            assertEquals(SINGLE, profile(true,single,null));
            assertEquals(SINGLE, profile(true,single,single));
            assertEquals(PAIR, profile(true,single,single==HOME?BACK:HOME));
            assertEquals(PAIR, profile(true,null,single));
            assertEquals(CLASSIC, profile(false,single,HOME));
        }
    }

    @Test public void defaultsAreTurnHomeAndShakeBack() {
        for (String saved : new String[]{null, "", "INVALID"}) {
            assertEquals(HOME, resolve(true, saved));
            assertEquals(BACK, resolve(false, saved));
        }
    }

    @Test public void eitherGestureCanUseEitherOfOnlyTwoActions() {
        assertArrayEquals(new Binding[]{BACK, HOME}, Binding.values());
        for (Binding turn : Binding.values()) {
            for (Binding shake : Binding.values()) {
                assertEquals(turn, resolve(true, turn.name()));
                assertEquals(shake, resolve(false, shake.name()));
            }
        }
    }
}
