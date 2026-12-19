package dev.round.wristback;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;

/** Android 15 can omit accessibility events when resuming an already open activity.
 * Ask the OS only for ACTIVITY_RESUMED in a three-second window, never a usage summary.
 * Keep no history. This helper is called only when interactive and unlocked. */
final class RecentApp {
    private final UsageStatsManager usage;
    private long lastSeen;
    RecentApp(Context c) { usage=c.getSystemService(UsageStatsManager.class); }

    static boolean granted(Context c) {
        if (Build.VERSION.SDK_INT < 35) return false;
        AppOpsManager ops=c.getSystemService(AppOpsManager.class);
        return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }
    String changed() {
        if (Build.VERSION.SDK_INT < 35 || usage==null) return null;
        long now=System.currentTimeMillis();
        if(lastSeen>now)lastSeen=0;
        long from=Math.max(lastSeen+1,now-3000);
        if(from>now)return null;
        try {
            UsageEvents events=usage.queryEvents(new UsageEventsQuery.Builder(from,now+1)
                    .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED).build());
            if(events==null)return null;
            UsageEvents.Event event=new UsageEvents.Event();
            String latest=null;
            while(events.getNextEvent(event)){
                if(event.getEventType()==UsageEvents.Event.ACTIVITY_RESUMED
                        &&event.getTimeStamp()>=lastSeen){
                    latest=event.getPackageName();
                    lastSeen=event.getTimeStamp();
                }
            }
            return latest;
        } catch(SecurityException unavailable){return null;}
    }
}
