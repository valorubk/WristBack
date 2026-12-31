package dev.round.wristback;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/** No receivers or jobs. All transitions are driven by MainActivity on the UI thread. */
final class ServiceRecovery implements RecoveryFlow.Device {
    static final boolean PERSONAL = "personal".equals(BuildConfig.BUILD_TYPE);
    private static final String WRITE = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String KEY = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
    private static final String AUTO = "optIn";
    private static boolean launchChecked;
    private final Activity activity;
    private final Options options;
    private final SharedPreferences prefs;
    private boolean active, afterStop;
    private String source = "NONE";
    private RecoveryFlow flow;
    private String exitHint;

    ServiceRecovery(Activity activity, Options options) {
        this.activity = activity;
        this.options = options;
        prefs = activity.getSharedPreferences("recovery", Activity.MODE_PRIVATE);
    }
    boolean granted() {
        return PERSONAL && activity.checkSelfPermission(WRITE) == PackageManager.PERMISSION_GRANTED;
    }
    boolean enabled() { return PERSONAL && prefs.getBoolean(AUTO, false); }
    boolean optIn(boolean value) {
        if (value && (!foreground() || !granted() || WristService.current == null)) return false;
        // Persist a deliberate opt-out before allowing disableSelf.
        SharedPreferences.Editor edit = prefs.edit().putBoolean(AUTO, value);
        if (value) markBound(edit, activity);
        else clearBound(edit);
        return edit.commit();
    }
    private static int boot(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException unknown) { return -1; }
    }
    private static void markBound(SharedPreferences.Editor edit, Context context) {
        edit.putInt("pid", Process.myPid()).putInt("boot", boot(context))
                .putInt("version", BuildConfig.VERSION_CODE).putLong("since", System.currentTimeMillis());
    }
    private static void clearBound(SharedPreferences.Editor edit) {
        edit.remove("pid").remove("boot").remove("version").remove("since");
    }
    static void bound(Context service) {
        if (!PERSONAL) return;
        SharedPreferences p = service.getSharedPreferences("recovery", Context.MODE_PRIVATE);
        if (p.getBoolean(AUTO, false)) {
            var edit = p.edit();
            markBound(edit, service);
            edit.apply();
        }
    }
    static void unbound(Context service) {
        if (!PERSONAL) return;
        SharedPreferences p = service.getSharedPreferences("recovery", Context.MODE_PRIVATE);
        if (!p.getBoolean(AUTO, false)) return;
        var edit = p.edit();
        clearBound(edit);
        try {
            String raw = Settings.Secure.getString(service.getContentResolver(), KEY);
            if (RecoveryPolicy.append(raw) != null) edit.putBoolean(AUTO, false);
        } catch (RuntimeException ignored) { /* Can't establish why we were unbound. */ }
        edit.apply();
    }
    void resume() {
        active = true;
        if (enabled() && !granted()) optIn(false);
    }
    void pause() {
        active = false;
        launchChecked = true;
        if (flow != null) flow.cancel();
        flow = null;
    }
    @Override public long elapsed() { return SystemClock.elapsedRealtime(); }
    @Override public boolean foreground() {
        return active && !activity.isFinishing() && activity.hasWindowFocus()
                && activity.getSystemService(PowerManager.class).isInteractive()
                && !activity.getSystemService(KeyguardManager.class).isDeviceLocked();
    }
    @Override public RecoveryFlow.State read() {
        try {
            String raw = Settings.Secure.getString(activity.getContentResolver(), KEY);
            if (raw == null || raw.isEmpty()) {
                int global = Settings.Secure.getInt(activity.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_ENABLED, -1);
                AccessibilityManager am = activity.getSystemService(AccessibilityManager.class);
                if (global != 0 || am == null || !am.getEnabledAccessibilityServiceList(
                        android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK).isEmpty())
                    return null;
            }
            return new RecoveryFlow.State(raw, WristService.current != null, granted(), enabled(),
                    options.paused(), afterStop);
        } catch (RuntimeException unavailable) { return null; }
    }
    @Override public boolean addService(String next) {
        // Package and setting are fixed. Never modify the global switch.
        return PERSONAL && foreground() && granted()
                && Settings.Secure.putString(activity.getContentResolver(), KEY, next);
    }

    private boolean stoppedAtLaunch() {
        if (Build.VERSION.SDK_INT < 35) return false;
        try {
            for (var start : activity.getSystemService(ActivityManager.class).getHistoricalProcessStartReasons(0)) {
                if (start.getPid() == Process.myPid() && activity.getPackageName().equals(start.getProcessName()))
                    return start.wasForceStopped();
            }
        } catch (RuntimeException | LinkageError unavailable) { /* no positive evidence */ }
        return false;
    }
    private boolean consumeEvidence() {
        boolean platform = stoppedAtLaunch();
        if (platform) source = "START";
        if (!enabled() || WristService.current != null) return platform;
        StopEvidence.Bound previous = new StopEvidence.Bound(prefs.getInt("pid", -1),
                prefs.getInt("boot", -1), prefs.getInt("version", -1), prefs.getLong("since", 0));
        // Consume on this launch, even if paused, permission changes or the write fails.
        var edit = prefs.edit();
        clearBound(edit);
        if (!edit.commit() || previous.pid() <= 0 || previous.version() != BuildConfig.VERSION_CODE
                || previous.boot() < 0 || previous.boot() != boot(activity)) return false;
        if (platform) return true;
        if (Build.VERSION.SDK_INT != 35) return false;
        try {
            for (ApplicationExitInfo info : activity.getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(activity.getPackageName(), 0, 16)) {
                if (!activity.getPackageName().equals(info.getProcessName())) continue;
                StopEvidence.Exit latest = new StopEvidence.Exit(info.getPid(),
                        info.getReason() == ApplicationExitInfo.REASON_USER_REQUESTED,
                        info.getDescription(), info.getTimestamp());
                boolean ok = StopEvidence.corroborates(previous, latest, boot(activity),
                        BuildConfig.VERSION_CODE, System.currentTimeMillis());
                if (ok) source = "EXIT";
                return ok;
            }
        } catch (RuntimeException unavailable) { /* offer manual recovery instead */ }
        return false;
    }
    void opened() {
        if (!foreground()) return;
        boolean first = !launchChecked;
        launchChecked = true;
        Intent intent = activity.getIntent();
        if (first) afterStop = consumeEvidence();
        if (WristService.current != null || flow != null) return;
        RecoveryFlow.State state = read();
        if (state == null) return;
        boolean launcher = intent != null && Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER);
        if (state.decision() == RecoveryPolicy.Decision.WAIT_FOR_BINDING ||
                (first && launcher && state.decision() == RecoveryPolicy.Decision.AUTO))
            begin(state, false);
    }
    void manual() {
        if (foreground() && !waiting() && granted()) begin(read(), true);
    }
    private void begin(RecoveryFlow.State state, boolean manual) {
        flow = new RecoveryFlow(this);
        boolean offline = noWlanOrDebug();
        RecoveryFlow.Result result = flow.begin(state, manual);
        if (flow.submitted()) {
            prefs.edit().putLong("time", System.currentTimeMillis()).putBoolean("auto", !manual)
                    .putBoolean("offline", offline && noWlanOrDebug())
                    .putString("outcome", result.name()).apply();
        }
    }
    private boolean noWlanOrDebug() {
        try {
            return Settings.Global.getInt(activity.getContentResolver(), "wifi_on", -1) == 0
                    && Settings.Global.getInt(activity.getContentResolver(), "adb_wifi_enabled", -1) == 0;
        } catch (RuntimeException unavailable) { return false; }
    }
    boolean waiting() { return flow != null && flow.result() == RecoveryFlow.Result.WAITING; }
    boolean tick() {
        if (!waiting()) return false;
        RecoveryFlow.Result result = flow.poll(WristService.current != null);
        if (waiting()) return false;
        if (flow.submitted()) {
            prefs.edit().putString("outcome", result.name())
                .putBoolean("offline", prefs.getBoolean("offline", false) && noWlanOrDebug()).apply();
        }
        return true;
    }
    boolean canManual() {
        if (!granted() || waiting() || WristService.current != null) return false;
        RecoveryFlow.State state = read();
        return state != null && (state.decision() == RecoveryPolicy.Decision.MANUAL
                || state.decision() == RecoveryPolicy.Decision.AUTO);
    }
    String summary() {
        if (WristService.current != null)
            return options.paused() ? "服务已连接 · 手势暂停" : "服务已连接";
        if (waiting()) return "已在名单，等待系统连接";
        if (flow != null) {
            switch (flow.result()) {
                case DENIED: return "系统拒绝离线恢复";
                case CHANGED: return "名单有变，已停止操作";
                case TIMEOUT: return "等待连接超时";
                case BLOCKED: return "状态变化，未执行恢复";
                default: break;
            }
        }
        RecoveryFlow.State state = read();
        if (state == null || state.decision() == RecoveryPolicy.Decision.INVALID) return "无法核实服务名单";
        if (RecoveryPolicy.listed(state.raw())) return "已启用，尚未连接";
        if (options.paused()) return "服务未启用 · 手势暂停";
        return afterStop ? "强停后未启用" : "未列入服务名单";
    }
    String previousExit() {
        if (exitHint != null) return exitHint;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                for (ApplicationExitInfo info : activity.getSystemService(ActivityManager.class)
                        .getHistoricalProcessExitReasons(activity.getPackageName(), 0, 16)) {
                    if (!activity.getPackageName().equals(info.getProcessName())) continue;
                    String why = switch (info.getReason()) {
                        case ApplicationExitInfo.REASON_USER_REQUESTED -> "用户请求或任务清理";
                        case ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "应用升级";
                        case ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "应用崩溃";
                        case ApplicationExitInfo.REASON_ANR -> "应用无响应";
                        case ApplicationExitInfo.REASON_LOW_MEMORY -> "可用内存不足";
                        case ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "权限变化";
                        default -> "其他原因";
                    };
                    return exitHint = shortTime(info.getTimestamp()) + " · " + why;
                }
            } catch (RuntimeException ignored) { /* system history is optional */ }
        }
        return exitHint = "无可用记录";
    }
    private static String shortTime(long ms) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.CHINA)
                .format(new Date(ms));
    }
    String lastAttempt() {
        long time = prefs.getLong("time", 0);
        if (time == 0) return "暂无恢复记录";
        String outcome = switch (prefs.getString("outcome", "")) {
            case "CONNECTED" -> "已连接";
            case "TIMEOUT" -> "等待超时";
            case "CHANGED" -> "名单有变";
            case "DENIED" -> "写入未获确认";
            default -> "未确认连接";
        };
        return shortTime(time) + "\n" + (prefs.getBoolean("auto", false) ? "打开时" : "手动")
                + "恢复 · " + outcome;
    }
    String report() {
        RecoveryFlow.State state = read();
        return "personal=" + PERSONAL + " granted=" + granted() + " opted=" + enabled()
                + " source=" + source + " armed=" + (prefs.getInt("pid",-1)==Process.myPid())
                + " stoppedAtLaunch=" + afterStop + " connected=" + (WristService.current != null)
                + " state=" + (state == null ? "UNKNOWN" : state.decision().name())
                + " last=" + prefs.getString("outcome", "NONE") + " automatic=" + prefs.getBoolean("auto",false)
                + " wlanAndDebugOff=" + prefs.getBoolean("offline",false) + " when=" + prefs.getLong("time",0);
    }
}
