package dev.round.wristback;

/** A bounded pre-roll in RAM. The recognizer never uses this class to decide a gesture. */
final class GestureTrace {
    static final int N=768;
    static final long WINDOW_MS=3500;
    private final long[] times=new long[N];
    private final boolean[] gyro=new boolean[N];
    private final float[] xs=new float[N], ys=new float[N], zs=new float[N];
    private final int[] lag=new int[N];
    private int pos, size, mostTurn, mostShake;
    private long began=-1, lastMotion, lastSave=-1;
    private float peakRoll, peakAccel;
    private final String mode;
    private final MotionDetector.Profile profile;
    private final int level, sign;
    private int warm, stale;
    private boolean blocked, wrongDirection;

    GestureTrace(String mode,int level,int sign){
        this(mode,level,sign,MotionDetector.Profile.CLASSIC);
    }
    GestureTrace(String mode,int level,int sign,MotionDetector.Profile profile) {
        this.mode=mode;this.level=level;this.sign=sign;this.profile=profile;
    }
    void ignored(boolean warmup){ if(warmup)warm++; else stale++; }
    void sample(long t, boolean g, float x,float y,float z,int delay,MotionDetector detector){
        times[pos]=t;gyro[pos]=g;xs[pos]=x;ys[pos]=y;zs[pos]=z;lag[pos]=delay;
        pos=(pos+1)%N;size=Math.min(size+1,N);
        float roll=g?Math.abs(x):0;
        float a=g?0:(float)Math.abs(Math.sqrt(x*x+y*y+z*z)-9.80665);
        if (roll>=1.0f || a>=2.6f || detector.shakeProgress()>0 || detector.turnProgress()>0) {
            if (began<0)began=t;
            lastMotion=t;
        }
        peakRoll=Math.max(peakRoll,roll);
        peakAccel=Math.max(peakAccel,a);
        mostTurn=Math.max(mostTurn,detector.turnProgress());
        mostShake=Math.max(mostShake,detector.shakeProgress());
        blocked|=detector.cooling(t);
        wrongDirection|=g&&sign!=0&&x*sign < -1.15f&&mostTurn==0;
    }
    boolean due(long time) {
        return began>=0 && (time-lastMotion>=550 || time-began>=3000);
    }
    Snapshot capture(long t,long wall,String action,String end) {
        boolean matched=!action.equals("NONE");
        long minGap=mode.equals("GLOBAL")?4500:500;
        if(!matched && (began<0 || (lastSave>=0 && t-lastSave<minGap))) {
            // Keep the ring so even a rate-limited candidate can precede a real match.
            if (began>=0 && t-began>3000) resetStats();
            return null;
        }
        if (size==0) return null;
        int count=0;
        int start=(pos-size+N)%N;
        for(int i=0;i<size;i++)if(times[(start+i)%N]>=t-WINDOW_MS)count++;
        if (count==0) return null;
        Snapshot s=new Snapshot(count);
        int j=0;
        for(int i=0;i<size;i++){
            int k=(start+i)%N;
            if(times[k]<t-WINDOW_MS)continue;
            s.dt[j]=(int)(times[k]-t);s.sensor[j]=gyro[k]?'G':'A';
            s.x[j]=xs[k];s.y[j]=ys[k];s.z[j]=zs[k];s.delay[j]=lag[k];j++;
        }
        String state=matched?"MATCH":blocked?"COOLDOWN":mostTurn>0||mostShake>0?"PARTIAL":
                wrongDirection?"DIRECTION":"MOTION";
        s.id=wall+"_"+Long.toUnsignedString(System.nanoTime())+".csv";
        s.profile=profile.name();
        s.header=wall+","+BuildConfig.VERSION_NAME+","+mode+","+level+","+sign+","+action+","+end+","+state+","+
                count+","+Math.round(peakRoll*100)+","+Math.round(peakAccel*100)+","+
                mostTurn+","+mostShake+","+warm+","+stale;
        lastSave=t;
        resetStats();
        return s;
    }
    private void resetStats(){
        began=-1;mostTurn=mostShake=0;peakRoll=peakAccel=0;
        warm=stale=0;blocked=wrongDirection=false;
    }
    static final class Snapshot {
        String id,header,profile;
        final int[] dt,delay;
        final char[] sensor;
        final float[] x,y,z;
        Snapshot(int n){
            dt=new int[n];delay=new int[n];sensor=new char[n];
            x=new float[n];y=new float[n];z=new float[n];
        }
        String encode(String result){
            StringBuilder out=new StringBuilder(80+dt.length*42);
            out.append(header).append(',').append(result).append(',').append(profile).append(",UNRATED\n");
            for(int i=0;i<dt.length;i++){
                out.append(dt[i]).append(',').append(sensor[i]).append(',').append(x[i]).append(',')
                   .append(y[i]).append(',').append(z[i]).append(',').append(delay[i]).append('\n');
            }
            return out.toString();
        }
    }
}
