package dev.round.wristback;
import org.junit.Test;
import static dev.round.wristback.Policy.Gate.*;
import static org.junit.Assert.*;
import java.util.Set;

public class PolicyTest {
    private static final String SELF="dev.round.wristback";
    private final Set<String> excluded=Set.of(Options.WMP,"other.app");
    @Test public void excludedAndSelf(){
        assertEquals(EXCLUDED,Policy.gate("dev.round.taptempo",SELF,true,false,false,excluded));
        assertEquals(EXCLUDED,Policy.gate("other.app",SELF,true,false,false,excluded));
        assertEquals(READY,Policy.gate("dev.round.taptempo",SELF,true,false,false,Set.of()));
        assertEquals(Policy.Gate.SELF,Policy.gate(SELF,SELF,true,false,false,excluded));
        assertEquals(WATCH_FACE,Policy.gate("com.xiaomi.miwear.home",SELF,true,false,false,excluded));
    }
    @Test public void sleepLockAndPause(){
        assertEquals(OFF,Policy.gate("app",SELF,false,false,false,excluded));
        assertEquals(OFF,Policy.gate("app",SELF,true,true,false,excluded));
        assertEquals(UNKNOWN,Policy.gate(null,SELF,true,false,false,excluded));
        assertEquals(PAUSED,Policy.gate("app",SELF,true,false,true,excluded));
        assertEquals(READY,Policy.gate("app",SELF,true,false,false,excluded));
    }
}
