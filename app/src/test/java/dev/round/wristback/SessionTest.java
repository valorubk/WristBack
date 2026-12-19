package dev.round.wristback;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class SessionTest {
    @Test public void repeatedForegroundTransitionsNeverExtendPhysicalWarmup(){
        long ready=MotionInput.readyTime(false,0,1000);
        assertEquals(1400,ready);
        ready=MotionInput.readyTime(true,ready,1100);
        assertEquals(1400,ready);
        ready=MotionInput.readyTime(true,ready,1350);
        assertEquals(1400,ready);
        assertEquals(1800,MotionInput.readyTime(true,ready,1800));
        assertEquals(2200,MotionInput.readyTime(false,ready,1800));
    }
}
