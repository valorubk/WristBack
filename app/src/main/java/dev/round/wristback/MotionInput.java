package dev.round.wristback;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

final class MotionInput implements SensorEventListener {
    interface Listener { String match(MotionDetector.Gesture action, int sign); }
    final SensorManager manager;
    final Listener listener;
    private final Journal journal;
    private final String mode;
    private final Options options;
    private GestureTrace trace;
    private long startAt, sampledAt;
    private int numAccel, numGyro, early, stale;
    private MotionDetector detector;
    private long readyAt, lastAcc, lastGyro;
    private final Runnable onTurnStart;
    private boolean turning;
    String lastMatchId;
    boolean hasAccel, hasGyro;

    MotionInput(Context c, String mode, Listener listener) {
        this(c, mode, listener, null);
    }
    MotionInput(Context c, String mode, Listener listener, Runnable onTurnStart) {
        this.listener = listener;
        this.onTurnStart = onTurnStart;
        this.mode=mode;
        options=new Options(c);
        journal=new Journal(c);
        manager = c.getSystemService(SensorManager.class);
    }
    boolean active() { return detector != null; }
    void start(int level, int sign, MotionDetector.Profile profile) {
        boolean reuse=active() && hasGyro && hasAccel && mode.equals("GLOBAL");
        finishSession(reuse);
        if(profile!=MotionDetector.Profile.CLASSIC) sign=0;
        detector = new MotionDetector(level, sign, profile);
        startAt=SystemClock.elapsedRealtime();
        // Keep the original warm-up deadline, drop queued samples from the preceding app.
        readyAt = readyTime(reuse,readyAt,startAt);
        lastMatchId=null;
        turning=false;
        trace=journal.enabled()?new GestureTrace(mode,level,sign,profile):null;
        numAccel=numGyro=early=stale=0;
        sampledAt=startAt;
        lastAcc = lastGyro = 0;
        if(!reuse) {
            hasGyro = subscribe(Sensor.TYPE_GYROSCOPE);
            hasAccel = subscribe(Sensor.TYPE_ACCELEROMETER);
        }
        if(trace!=null)journal.state("START,"+mode+","+level+","+sign+","+hasGyro+","+hasAccel+","+(reuse?"REUSE":"COLD"));
    }
    boolean subscribe(int type) {
        Sensor sensor = manager.getDefaultSensor(type);
        return sensor != null && manager.registerListener(this, sensor, 20000, 0);
    }
    static long readyTime(boolean reuse,long oldReady,long start) {
        return reuse?Math.max(oldReady,start):start+400;
    }
    void stop() { finishSession(false); }
    private void finishSession(boolean reuse) {
        if (detector != null && !reuse) manager.unregisterListener(this);
        if(trace!=null) {
            long now=SystemClock.elapsedRealtime();
            journal.save(trace.capture(sampledAt,System.currentTimeMillis()-(now-sampledAt),"NONE","STOP"),"NO_MATCH");
            journal.state("STOP,"+mode+","+(now-startAt)+","+numGyro+","+numAccel+","+early+","+stale);
            trace=null;
        }
        detector = null;
    }
    @Override public void onSensorChanged(SensorEvent event) {
        if (detector == null) return;
        long t = event.timestamp / 1000000L;
        long now=SystemClock.elapsedRealtime();
        if(t<readyAt || now-t>280){
            if (t<readyAt)early++;else stale++;
            if(trace!=null)trace.ignored(t<readyAt);
            return;
        }
        float[] v = event.values;
        MotionDetector.Gesture a;
        boolean gyro=event.sensor.getType()==Sensor.TYPE_GYROSCOPE;
        if (gyro) {
            if (t-lastGyro < 10) return;
            lastGyro=t;numGyro++;
            a = detector.gyro(t, v[0], v[1], v[2]);
            if(onTurnStart!=null){
                boolean earlyTurn=detector.turnStarting();
                if(earlyTurn && !turning) {
                    MotionDetector session=detector;
                    onTurnStart.run();
                    if(session!=detector) return; // Foreground changed while checking the gesture.
                }
                turning=earlyTurn;
            }
        } else {
            if (t-lastAcc < 10) return;
            lastAcc=t;numAccel++;
            a = detector.accel(t, v[0], v[1], v[2]);
        }
        sampledAt=t;
        GestureTrace.Snapshot snapshot=null;
        if(trace!=null) {
            trace.sample(t,gyro,v[0],v[1],v[2],(int)(now-t),detector);
            if(a!=MotionDetector.Gesture.NONE || (!detector.waiting() && trace.due(t)))
                snapshot=trace.capture(t,System.currentTimeMillis()-(now-t),a.name(),
                        a==MotionDetector.Gesture.NONE?"WINDOW":mode.equals("GLOBAL")?
                        options.binding(a).name():"PREVIEW");
        }
        if(a!=MotionDetector.Gesture.NONE) {
            // Navigation may synchronously change the foreground and stop this source.
            lastMatchId=snapshot==null?null:snapshot.id;
            String result=listener.match(a,detector.lastTurnSign());
            journal.save(snapshot,result);
        } else if(snapshot!=null)journal.save(snapshot,"NO_MATCH");
    }
    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    static void pulse(Context c) {
        Vibrator vibrator = c.getSystemService(Vibrator.class);
        if (vibrator != null && vibrator.hasVibrator())
            vibrator.vibrate(VibrationEffect.createOneShot(32, VibrationEffect.DEFAULT_AMPLITUDE));
    }
}
