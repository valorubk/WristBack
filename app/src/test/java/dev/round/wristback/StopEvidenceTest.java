package dev.round.wristback;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.round.wristback.StopEvidence.*;

public class StopEvidenceTest {
    private static final Bound ARMED = new Bound(23,4,9,200);
    private static final Exit FORCED = new Exit(23,true,"[FORCE STOP] example",300);

    @Test public void requiresExactSubreasonEvenForUserRequested() {
        assertTrue(corroborates(ARMED,FORCED,4,9,400));
        assertTrue(corroborates(ARMED,new Exit(23,true,"[FORCE STOP]",300),4,9,400));
        for (String label : new String[]{null, "", "stop", "[REMOVE TASK]", "[FORCE STOP]x",
                "ignored [FORCE STOP]", "[FORCE STOPPED]"}) {
            assertFalse(corroborates(ARMED,new Exit(23,true,label,300),4,9,400));
        }
        assertFalse(corroborates(ARMED,new Exit(23,false,"[FORCE STOP]",300),4,9,400));
    }
    @Test public void missingArmingOrStaleExitDoesNotEnable() {
        assertFalse(corroborates(null,FORCED,4,9,400));
        assertFalse(corroborates(ARMED,null,4,9,400));
        assertFalse(corroborates(ARMED,FORCED,5,9,400));
        assertFalse(corroborates(ARMED,FORCED,-1,9,400));
        assertFalse(corroborates(ARMED,FORCED,4,10,400));
        assertFalse(corroborates(ARMED,FORCED,4,9,299));
        assertFalse(corroborates(new Bound(23,4,9,301),FORCED,4,9,400));
        assertFalse(corroborates(new Bound(24,4,9,200),FORCED,4,9,400));
    }
}
