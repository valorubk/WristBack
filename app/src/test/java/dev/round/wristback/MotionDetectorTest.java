package dev.round.wristback;

import static org.junit.Assert.*;
import static dev.round.wristback.MotionDetector.Gesture.*;

import org.junit.Test;
import static dev.round.wristback.MotionDetector.Profile.*;
import java.util.ArrayList;
import java.util.List;

/** Synthetic signals exercise the state machine only, not real-world recognition accuracy. */
public class MotionDetectorTest {
    private final List<MotionDetector.Gesture> matches = new ArrayList<>();
    private MotionDetector detector = new MotionDetector(1, 0);
    private long time;
    private void feed(int count, double rotation, double cross, double linear) {
        for(int i=0;i<count;i++) {
            time += 20;
            var g = detector.gyro(time,rotation,cross,0);
            var a = detector.accel(time,linear,0,9.81);
            if(g != NONE) matches.add(g);
            if(a != NONE) matches.add(a);
        }
    }
    private void turn(int direction, int halfTurns, double velocity) {
        feed(4,0,0,0);
        for (int i=0;i<halfTurns;i++)
            feed(8,((i&1)==0?1:-1)*direction*velocity,0,0);
    }
    private void shake(int phases){
        feed(10,0,0,0);
        for(int i=0;i<phases;i++)feed(6,0,0,((i&1)==0?1:-1)*14);
    }
    @Test public void sameSensorTickForUnboundAndClassic() {
        for(int level=0;level<=2;level++){
            var a=new MotionDetector(level,0,CLASSIC);
            var b=new MotionDetector(level,0,SINGLE);
            int count=0;
            for(int i=0;i<100;i++){
                double x=i<10?0:i<16?24:i<22?-24:0;
                var expected=a.accel(i*20,x,0,9.81);
                assertEquals(expected,b.accel(i*20,x,0,9.81));
                if(expected==SHAKE)count++;
                assertFalse(b.waiting());
            }
            assertEquals(1,count);
        }
    }
    @Test public void oneShakeWaitsOnlyInPairProfile() {
        var single=new MotionDetector(1,0,SINGLE);
        var pair=new MotionDetector(1,0,PAIR);
        long first=-1,result=-1;
        for(int i=0;i<100;i++){
            double x=i<10?0:i<16?14:i<22?-14:0;
            if(single.accel(i*20,x,0,9.81)==SHAKE)first=i*20;
            if(pair.accel(i*20,x,0,9.81)==SHAKE)result=i*20;
        }
        assertTrue(first>0);
        assertTrue(result-first>=MotionDetector.PAIR_MS);
        assertTrue(result-first<=MotionDetector.PAIR_MS+20);
    }
    @Test public void twoCompleteShakesProduceOneDoubleNoSingle() {
        detector=new MotionDetector(1,0,PAIR);
        shake(4);
        assertEquals(List.of(DOUBLE_SHAKE),matches);
        feed(70,0,0,0);
        assertEquals(List.of(DOUBLE_SHAKE),matches);
    }
    @Test public void incompleteSecondCycleIsStillOneShake() {
        detector=new MotionDetector(1,0,PAIR);
        shake(3);
        feed(45,0,0,0);
        assertEquals(List.of(SHAKE),matches);
    }
    @Test public void sensorGapOrReplacedSessionCancelsPendingShake() {
        detector=new MotionDetector(1,0,PAIR);
        shake(2);
        assertTrue(detector.waiting());
        time+=300;
        feed(40,0,0,0);
        assertTrue(matches.isEmpty());
        shake(2);
        assertTrue(detector.waiting());
        detector=new MotionDetector(1,0,PAIR);
        feed(40,0,0,0);
        assertTrue(matches.isEmpty());
    }
    @Test public void shakeOnlyProfilesIgnoreDominantRoll() {
        for(var mode:List.of(SINGLE,PAIR)){
            detector=new MotionDetector(1,0,mode);
            turn(1,2,6);
            feed(40,0,0,0);
            assertTrue(matches.isEmpty());
        }
    }
    @Test public void oneTurnThenCooldown() {
        turn(1,2,5);turn(1,2,5);
        assertEquals(List.of(TURN), matches);
        assertEquals(1,detector.lastTurnSign());
        feed(80,0,0,0);turn(-1,2,5);
        assertEquals(List.of(TURN,TURN),matches);
        assertEquals(-1,detector.lastTurnSign());
    }
    @Test public void outwardAloneDoesNotFireOrCarryOverAfterGap() {
        turn(1,1,6);time+=400;turn(-1,1,6);
        assertTrue(matches.isEmpty());
    }
    @Test public void learnedDirectionRejectsOpposite() {
        detector=new MotionDetector(1,-1);
        turn(1,2,6);
        assertTrue(matches.isEmpty());
        feed(40,0,0,0);turn(-1,2,6);
        assertEquals(List.of(TURN),matches);
    }
    @Test public void changingSensitivityChangesRequiredTravel() {
        turn(1,2,3.2);
        assertTrue(matches.isEmpty());
        detector = new MotionDetector(2,0);
        turn(1,2,3.2);
        assertEquals(List.of(TURN), matches);
    }
    @Test public void oneDirectionalPushOrSpikeDoesNotFire() {
        shake(1);feed(28,0,0,0);feed(1,0,0,22);feed(50,0,0,0);
        assertTrue(matches.isEmpty());
    }
    @Test public void singleShakeThenCooldown() {
        shake(2);shake(2);
        assertEquals(List.of(SHAKE),matches);
    }
    @Test public void firstCompleteMotionAlreadyMatches() {
        turn(1,2,5);
        assertEquals(List.of(TURN),matches);
        feed(80,0,0,0);
        shake(2);
        assertEquals(List.of(TURN,SHAKE),matches);
    }
    @Test public void dominantRollHasPriorityOverConcurrentImpulses() {
        feed(5,0,0,0);
        for(int i=0;i<4;i++)feed(7,i%2==0?7:-7,0,i%2==0?12:-12);
        assertEquals(List.of(TURN),matches);
    }
    @Test public void quietGravityAndOtherAxesDoNotCount() {
        feed(200,0,0,0);
        for(int i=0;i<10;i++) feed(7,i%2==0?5:-5,9,0);
        assertTrue(matches.isEmpty());
    }
}
