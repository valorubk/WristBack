package dev.round.wristback;

import static dev.round.wristback.Face.*;

import dev.round.wristback.MotionDetector.Gesture;
import dev.round.wristback.MotionDetector.Profile;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private enum Page { MAIN, LIST, MODE, HOLD, BIND, CONFIRM, TRIAL, TUNE, ACCESS, DIAGNOSIS, CONSENT, OFFLINE, LOGS, DETAIL }
    private static final String[] LEVELS = {"稳健", "标准", "灵敏"};
    private Page page = Page.MAIN;
    private LogFiles.Item selectedLog;
    private int logY;
    private Journal journal;
    private Face face;
    private Options options;
    private ServiceRecovery recovery;
    private String notice;
    private boolean leavingTask, openingSettings, taskFlagApplied;
    private final android.os.Handler recoveryHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable checkOpen = () -> {
        if (!this.resumed || this.setupPending || !hasWindowFocus() || page != Page.MAIN) return;
        recovery.opened();
        if (recovery.waiting() || !this.connected) show(Page.MAIN);
    };
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private boolean resumed, connected, setupListed, setupPending;
    private static final int PAIR_REQUEST = 16;
    private int mainY;
    private MotionInput practice;
    private float startX, startY;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        options = new Options(this);
        recovery = new ServiceRecovery(this, options);
        journal = new Journal(this);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
        if (saved != null) {
            mainY = saved.getInt("mainY");
            target=Gesture.valueOf(saved.getString("gesture","SHAKE"));
            page = Page.valueOf(saved.getString("page", "MAIN"));
        }
        show(page);
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page.name());
        out.putString("gesture",target.name());
        out.putInt("mainY", page == Page.MAIN ? face.scroll.getScrollY() : mainY);
    }
    @Override protected void onResume() {
        super.onResume();
        leavingTask = openingSettings = false;
        resumed=true; WristService.ownWindow(true);
        recovery.resume();
        taskFlagApplied = applyTaskVisibility(options.hideRecents());
        if (page == Page.CONSENT || page == Page.OFFLINE) show(Page.ACCESS);
        if (hasWindowFocus() && page == Page.MAIN) scheduleCheck();
        if (page == Page.TRIAL) beginPractice();
        if (showsStatus()) {
            show(page);
            status.run();
        }
    }
    private boolean showsStatus() {
        return page == Page.MAIN || page == Page.ACCESS || page == Page.DIAGNOSIS;
    }
    private void scheduleCheck() {
        recoveryHandler.removeCallbacks(checkOpen);
        recoveryHandler.postDelayed(checkOpen, 350);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && resumed && page == Page.MAIN) scheduleCheck();
        else recoveryHandler.removeCallbacks(checkOpen);
    }
    @Override public void dump(String prefix, java.io.FileDescriptor fd,
                               java.io.PrintWriter out, String[] args) {
        super.dump(prefix, fd, out, args);
        if (recovery != null) out.println("WristBackRecovery " + recovery.report() + " screen=" + page
                + " hidden=" + options.hideRecents() + " taskFlag=" + taskFlagApplied);
    }
    private final Runnable status=new Runnable(){
        @Override public void run(){
            if(!resumed || !showsStatus())return;
            if(recovery.tick() || connected!=(WristService.current!=null)) show(page);
            face.scroll.removeCallbacks(this);
            face.scroll.postDelayed(this,recovery.waiting()?200:1200);
        }
    };
    @Override protected void onPause() {
        resumed=false;
        recoveryHandler.removeCallbacks(checkOpen);
        recovery.pause();
        endPractice();
        face.scroll.removeCallbacks(status);
        WristService.ownWindow(false);
        super.onPause();
    }
    @SuppressWarnings("deprecation")
    private boolean applyTaskVisibility(boolean hidden) {
        if (!isTaskRoot()) return false;
        try {
            for (var task : getSystemService(android.app.ActivityManager.class).getAppTasks()) {
                var info = task.getTaskInfo();
                if (info == null || info.baseIntent == null) continue;
                int taskId = Build.VERSION.SDK_INT >= 29 ? info.taskId : info.id;
                if (taskId != getTaskId() || !getComponentName().equals(info.baseIntent.getComponent()))
                    continue;
                int flag = Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS;
                if (((info.baseIntent.getFlags() & flag) != 0) != hidden) {
                    task.setExcludeFromRecents(hidden);
                    info = task.getTaskInfo();
                }
                return info != null && info.baseIntent != null &&
                        ((info.baseIntent.getFlags() & flag) != 0) == hidden;
            }
        } catch (RuntimeException unavailable) {
            // A task can disappear while Android is relaunching it. Retry on next resume.
        }
        return false;
    }
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        leavingTask = true;
    }
    @Override protected void onStop() {
        super.onStop();
        // Some watch launchers show tasks even with excludeFromRecents. Only close our
        // own UI on an explicit departure. Never tear down a settings or pairing flow.
        if (RecentsPolicy.removeOnLeave(options.hideRecents(), leavingTask, isTaskRoot(),
                setupPending, openingSettings, isChangingConfigurations(), isFinishing(),
                getSystemService(android.os.PowerManager.class).isInteractive(),
                getSystemService(android.app.KeyguardManager.class).isDeviceLocked())) {
            finishAndRemoveTask();
        }
    }
    @Override protected void onDestroy() { loader.shutdownNow();super.onDestroy(); }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { back(); }
    private void back() {
        if(page==Page.MAIN) {
            if (RecentsPolicy.removeOnBack(options.hideRecents(), isTaskRoot())) finishAndRemoveTask();
            else if (!isTaskRoot() || !moveTaskToBack(false)) finish();
        }
        else if(page==Page.DIAGNOSIS || page==Page.CONSENT || page==Page.OFFLINE) show(Page.ACCESS);
        else if(page==Page.DETAIL) show(Page.LOGS);
        else if(page==Page.TRIAL) show(Page.CONFIRM);
        else show(Page.MAIN);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
            startX=event.getX();startY=event.getY();
        } else if (event.getActionMasked()==MotionEvent.ACTION_UP && page!=Page.MAIN
                && event.getX()-startX>face.d(72) && Math.abs(event.getY()-startY)<face.d(38)) {
            MotionEvent cancel=MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();
            back();return true;
        }
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if (e.getAction()==MotionEvent.ACTION_SCROLL && e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)){
            face.scroll.scrollBy(0, Math.round(-e.getAxisValue(MotionEvent.AXIS_SCROLL)*face.d(40)));
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    private void show(Page next) {
        if(face!=null) {
            if(page==Page.MAIN) mainY=face.scroll.getScrollY();
            if(page==Page.LOGS) logY=face.scroll.getScrollY();
            face.scroll.removeCallbacks(status);
            endPractice();
        }
        connected = WristService.current!=null;
        page=next==Page.DETAIL&&selectedLog==null?Page.LOGS:next;
        face=new Face(this);
        switch(page) {
            case MAIN:main();break;
            case LIST:exclusions();break;
            case TUNE:tune();break;
            case MODE:modeMenu();break;
            case HOLD:holdMenu();break;
            case BIND:binding();break;
            case CONFIRM:confirmMenu();break;
            case TRIAL:trial();break;
            case ACCESS:access();break;
            case DIAGNOSIS:diagnosis();break;
            case CONSENT:consent();break;
            case OFFLINE:confirmOffline();break;
            case LOGS:logs();break;
            case DETAIL:details();break;
        }
        setContentView(face.scroll);
        Face shown=face;
        if (page == Page.MAIN) shown.scroll.post(()->shown.scroll.scrollTo(0,mainY));
        if(resumed && showsStatus())
            shown.scroll.postDelayed(status,recovery.waiting()?200:1200);
    }
    private Face.Row toggle(int mark,int color,String title,String desc,String key) {
        Face.Row r=face.new Row(mark,color,title,desc,SWITCH,()->{});
        r.select(options.on(key));
        r.setOnClickListener(v->{
            options.toggle(key);
            if (options.on(Options.FEEDBACK)) MotionInput.pulse(this);
            if (Options.FEEDBACK.equals(key)) r.select(options.on(key));
            else show(Page.MAIN);
        });
        return r;
    }
    private String destination(Binding value){
        return value==Binding.BACK?"返回上一级":"回到主页";
    }
    private String modeName(boolean shakesOnly) {
        return shakesOnly?"单晃 / 双晃":"翻腕 / 晃腕";
    }
    private void modeMenu(){
        face.header("手势模式",this::back);
        for(boolean pair:new boolean[]{false,true}){
            boolean active=options.shakesOnly()==pair;
            Face.Row row=face.new Row(pair?SHAKE_ICON:TURN_ICON,pair?BLUE:MINT,modeName(pair),
                    pair?"只用快速晃动手腕":"翻腕保亮 · "+holdLabel(options.holdMillis()),CHECK,()->{
                options.setShakesOnly(pair);
                mainY=0;
                show(Page.MAIN);
            });
            row.select(active);
            if(Build.VERSION.SDK_INT>=30)row.setStateDescription(active?"已选择":"未选择");
        }
        face.note("翻腕时容易息屏，可在首页调整「翻腕保亮」。");
        face.note("单晃沿用晃腕的设置。首次使用时，点双晃选择操作。");
    }
    private String holdLabel(int ms) {
        return ms==0?"关闭":String.format(Locale.CHINA,"%.1f 秒",ms/1000f);
    }
    private void holdMenu() {
        face.header("翻腕保亮",this::back);
        face.note("从翻腕起手时开始计时");
        for(int ms:new int[]{600,TurnGuard.DEFAULT_MS,1200,0}){
            boolean selected=ms==options.holdMillis();
            Face.Row row=face.new Row(LIGHT_ICON,AMBER,holdLabel(ms),ms==TurnGuard.DEFAULT_MS?"默认":null,CHECK,()->{
                options.setNumber(Options.TURN_HOLD,ms);
                show(Page.MAIN);
            });
            row.select(selected);
            if(Build.VERSION.SDK_INT>=30)row.setStateDescription(selected?"已选择":"未选择");
        }
        face.note("只在翻腕已开启时生效。起手后短暂保持亮屏，给手腕留出回正时间。");
        face.note("不改变抬腕亮屏。若没完成翻腕，到时松开保亮，系统仍可息屏。");
        face.note("实验功能，可能略增耗电。");
    }
    private int tint(Gesture gesture){return gesture==Gesture.SHAKE?BLUE:MINT;}
    private void gestureRow(Gesture gesture) {
        Binding value=options.binding(gesture);
        Runnable configure=()->{ target=gesture;show(Page.BIND); };
        String name=gestureName(gesture);
        if(value==null){
            face.new Row(DOUBLE_ICON,MINT,name,"未绑定 · 点按设置",ARROW,configure);
            return;
        }
        String timing="一次";
        if(options.shakesOnly()) timing=gesture==Gesture.DOUBLE_SHAKE?"两次":
                options.profile()==Profile.PAIR?"稍候":"立即";
        Face.Row row=face.new Row(value==Binding.BACK?BACK:HOME,tint(gesture),name,
                timing+" · "+destination(value)+" ›",SWITCH,configure);
        row.subtitle.setHorizontallyScrolling(false);
        row.subtitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,face.d(10.5f));
        row.select(options.enabled(gesture));
        row.setContentDescription(name+"，"+timing+"，"+destination(value)+"，点按修改操作");
        row.trailing.setContentDescription(name+"开关");
        row.trailing.setOnClickListener(v->{
            options.toggle(gesture);
            if(options.on(Options.FEEDBACK)) MotionInput.pulse(this);
            show(Page.MAIN);
        });
        row.post(()->{
            android.graphics.Rect zone=new android.graphics.Rect();
            row.trailing.getHitRect(zone);
            zone.top=0;zone.bottom=row.getHeight();zone.left-=face.d(6);zone.right=row.getWidth();
            row.setTouchDelegate(new android.view.TouchDelegate(zone,row.trailing));
        });
    }
    private void binding(){
        face.header(gestureName(target),this::back);
        face.note(target==Gesture.DOUBLE_SHAKE?"快速连晃两次时执行":"做一次时执行");
        for(Binding choice:Binding.values()){
            boolean selected=choice==options.binding(target);
            Face.Row r=face.new Row(choice==Binding.BACK?BACK:HOME,MINT,destination(choice),null,CHECK,()->{
                options.bind(target,choice);
                if(options.on(Options.FEEDBACK))MotionInput.pulse(this);
                show(Page.MAIN);
            });
            r.select(selected);
            if(Build.VERSION.SDK_INT>=30)r.setStateDescription(selected?"已选择":"未选择");
        }
        if(target==Gesture.DOUBLE_SHAKE && options.binding(target)!=null){
            face.button("解除双晃绑定",false,()->{
                options.unbindDouble();
                show(Page.MAIN);
            });
        }
        if(options.shakesOnly()) face.note("双晃未绑定、已关闭或与单晃操作相同时，单晃立即执行。两者操作不同时，单晃等待约 0.44 秒。");
        else face.note("两种手势可分别设置");
    }
    private void main() {
        boolean paused=options.paused();
        face.title(connected,paused,()->show(Page.ACCESS));
        if (!connected) {
            if (recovery.waiting()) {
                face.note(recovery.summary()).setTextColor(AMBER);
            } else if (recovery.canManual()) {
                offlineButton();
                if (Build.VERSION.SDK_INT >= 30) {
                    if (PairSession.hasIdentity(this)) reconnectButton();
                    else face.button("输入六位配对码",false,()->setup(PairActivity.PAIR));
                }
            } else if (Build.VERSION.SDK_INT >= 30 && PairSession.hasIdentity(this)) {
                reconnectButton();
            } else {
                face.button("开启无障碍服务",true,()->show(Page.ACCESS));
                if (Build.VERSION.SDK_INT >= 30)
                    face.button("输入六位配对码",false,()->setup(PairActivity.PAIR));
            }
            face.new Row(SERVICE,AMBER,"无障碍设置",recovery.summary(),ARROW,()->show(Page.ACCESS));
        }
        else if(options.on(Options.PAUSE)) face.button("恢复手势",true,()->{
            options.toggle(Options.PAUSE);show(Page.MAIN);
        });
        for(Gesture g:options.gestures()) gestureRow(g);
        face.new Row(MODE_ICON,WHITE,"手势模式",modeName(options.shakesOnly()),ARROW,()->show(Page.MODE));
        String hold=holdLabel(options.holdMillis());
        if(options.shakesOnly())hold="仅翻腕模式生效";
        else if(!options.enabled(Gesture.TURN))hold="翻腕已停用";
        else if(options.holdMillis()!=0)hold=hold+" · 实验功能";
        face.new Row(LIGHT_ICON,AMBER,"翻腕保亮",hold,ARROW,()->show(Page.HOLD));
        face.new Row(TEST,WHITE,"手势确认",confirmationCount(),ARROW,()->show(Page.CONFIRM));
        face.new Row(EXCLUDE,WHITE,"排除应用","已排除 "+options.excluded().size()+" 个",ARROW,()->show(Page.LIST));
        face.new Row(HISTORY,AMBER,"动作日志",journal.enabled()?"本机记录 · 可反馈":"记录已关闭",ARROW,()->{logY=logPage=0;show(Page.LOGS);});
        face.new Row(TUNE,BLUE,"灵敏度",LEVELS[options.level()],ARROW,()->show(Page.TUNE));
        toggle(HAPTIC,WHITE,"振动反馈",null,Options.FEEDBACK);
        boolean hidden = options.hideRecents();
        Face.Row cards=face.new Row(CARDS,BLUE,"隐藏最近任务",
                !taskFlagApplied ? "下次启动时重试" : hidden ? "保留应用列表图标" : "清理可能停用腕返",
                SWITCH,()->{
                    boolean next = !options.hideRecents();
                    options.hideRecents(next);
                    taskFlagApplied = applyTaskVisibility(next);
                    show(Page.MAIN);
                });
        cards.select(hidden);
        toggle(POWER,AMBER,"暂停手势","保留当前设置",Options.PAUSE);
        face.new Row(SERVICE,WHITE,"无障碍服务",connected?"已连接":"未连接",ARROW,()->show(Page.ACCESS));
        face.note("腕返  "+BuildConfig.VERSION_NAME+"   ·   仅亮屏识别");
    }

    private void reconnectButton() {
        face.button("免码恢复无障碍",true,()->setup(PairActivity.RECONNECT))
                .setFilterTouchesWhenObscured(true);
    }

    @SuppressWarnings("deprecation")
    private void setup(String action) {
        if (!resumed || setupPending) return;
        if (Build.VERSION.SDK_INT < 30 ||
                (WristService.current != null && !PairActivity.FORGET.equals(action))) {
            show(Page.ACCESS);
            return;
        }
        setupPending=true;
        setupListed=false;
        startActivityForResult(new Intent(this,PairActivity.class).setAction(action),PAIR_REQUEST);
    }

    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==PAIR_REQUEST) {
            setupPending=false;
            setupListed = result==RESULT_OK;
            show(Page.ACCESS);
        }
    }

    private void settings(String action) {
        openingSettings = true;
        try {startActivity(new Intent(action));}
        catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            openingSettings = false;
            android.widget.Toast.makeText(this,"此固件未开放此入口",android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void access(){
        face.header("无障碍服务",this::back);
        if (notice != null) { face.note(notice).setTextColor(AMBER); notice=null; }
        if (ServiceRecovery.PERSONAL) {
            Face.Row auto = face.new Row(POWER,MINT,"打开时恢复",
                    recovery.enabled()?"强停后打开时尝试":recovery.granted()?"仅在前台生效":"需电脑授权",SWITCH,()->{
                if(recovery.enabled()){
                    if (!recovery.optIn(false)) notice="保存失败，请重试";
                    show(Page.ACCESS);
                } else show(Page.CONSENT);
            });
            auto.select(recovery.enabled());
            auto.setFilterTouchesWhenObscured(true);
        }
        face.new Row(HISTORY,BLUE,"断连诊断",recovery.summary(),ARROW,()->show(Page.DIAGNOSIS));
        boolean supported=Build.VERSION.SDK_INT>=30;
        boolean saved=supported && PairSession.hasIdentity(this);
        if (!connected) {
            if (recovery.waiting()) {
                face.note("正在等待系统连接，最多 8 秒。");
                return;
            }
            if (recovery.canManual()) offlineButton();
            if (setupListed) face.note("已加入服务名单，等待系统连接。若一直未连接，请检查系统限制。");
            if (supported) {
                if (saved) {
                    reconnectButton();
                    face.note("开启无线调试后点上方按钮。腕返会自动连接本机，尝试启用服务，无需再取码。");
                } else {
                    face.button("输入六位配对码",true,()->setup(PairActivity.PAIR));
                    face.note("打开「无线调试 → 与新设备配对」。记下六位码，用表冠回应用列表，再打开腕返输入。");
                    face.note("旧版 WristBack-Setup 无法复用，升级后需再配对一次。");
                }
                face.button("打开开发者选项",false,()->settings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            }
            face.button("打开系统设置",!supported,()->settings(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            face.note("没有 WLAN 时，也可尝试从系统的无障碍菜单启用腕返。");
            if (saved) {
                face.note("若系统已移除 WristBack，请获取新的六位码。");
                face.button("重新配对",false,()->setup(PairActivity.PAIR));
            }
        } else {
            face.note("服务已连接，无需重复配对。回到其他应用后手势生效。");
            face.button("返回设置",true,this::back);
        }
        if (saved) {
            face.note("仅在可信 WLAN 上使用。用完请关闭无线调试，保留 WristBack 配对即可免码恢复。");
            face.button("忘记本机配对",false,()->setup(PairActivity.FORGET));
        }
        face.note("仅用前台应用包名判断是否暂停，不读取屏幕文字。动作在手表本地处理。");
        if(connected){
            setupListed=false;
            face.note(recovery.enabled()?"关闭服务也会关闭「打开时恢复」。写入权限需另行撤销。":"临时停用请用「暂停手势」。关闭服务后需手动恢复。");
            TextView disable=face.button("关闭无障碍服务",false,()->{});
            disable.setOnClickListener(v->{
                disable.setText("再点一次确认关闭");
                disable.setTextColor(AMBER);
                disable.setOnClickListener(t->{
                    if (recovery.enabled() && !recovery.optIn(false)) {
                        notice="无法保存关闭状态，请重试";
                        show(Page.ACCESS);
                        return;
                    }
                    if(WristService.current!=null) WristService.current.disableSelf();
                    mainY=0;show(Page.MAIN);
                });
            });
        }
    }

    private void offlineButton() {
        face.button("离线恢复无障碍",true,()->show(Page.OFFLINE)).setFilterTouchesWhenObscured(true);
    }
    private void confirmOffline(){
        face.header("离线恢复",this::back);
        face.note("仅启用腕返的无障碍服务，用于识别前台应用和执行返回。不连接无线调试。");
        face.button("确认恢复腕返",true,()->{
            recovery.manual();
            show(Page.ACCESS);
        }).setFilterTouchesWhenObscured(true);
        face.button("取消",false,this::back);
    }
    private void consent(){
        face.header("打开时恢复",this::back);
        if (!recovery.granted()) {
            face.note("写入安全设置未授权。仅在你信任的电脑上为个人版授权一次，详见安装指南。");
            face.note("无需此权限也可使用免码恢复。");
        } else if (WristService.current == null) {
            face.note("请先启用腕返，连接后再开启此功能。");
        } else {
            face.note("强停后打开腕返时，允许自动恢复腕返的无障碍服务。暂停时不恢复。");
            face.note("写入权限可改多项安全设置。关闭此开关不会撤权，需由电脑单独撤销。");
            face.button("同意并开启",true,()->{
                if (!recovery.optIn(true)) notice="未能开启，请检查服务与授权";
                show(Page.ACCESS);
            }).setFilterTouchesWhenObscured(true);
        }
        face.button("返回",false,this::back);
    }
    private void diagnosis(){
        face.header("断连诊断",this::back);
        face.note(recovery.summary()).setTextColor(connected?MINT:AMBER);
        RecoveryFlow.State state = recovery.read();
        String list = state == null || state.decision()==RecoveryPolicy.Decision.INVALID
                ? "无法核实" : RecoveryPolicy.listed(state.raw()) ? "有腕返" : "没有腕返";
        face.note("服务名单 · "+list+"\n实际连接 · "+(connected?"已连接":"未连接"));
        if (connected) {
            face.note(options.paused()?"手势处于暂停状态，请检查首页开关。":
                    "腕返界面、锁屏和表盘内不识别手势。请在未排除的应用内试用。");
        } else if (state != null && RecoveryPolicy.listed(state.raw())) {
            face.note("已在名单，重复写入不能确保重连。请解锁并检查系统限制。");
        }
        if (ServiceRecovery.PERSONAL) {
            face.note("安全设置写入 · "+(recovery.granted()?"已授权":"未授权")
                    +"\n打开时恢复 · "+(recovery.enabled()?"已开启":"已关闭"));
            face.note("上次离线恢复\n"+recovery.lastAttempt());
        }
        face.note("主进程上次退出\n"+recovery.previousExit());
        face.note("退出记录仅供排查，不一定是本次断连的原因。");
        face.button("重新检查",false,()->show(Page.DIAGNOSIS));
    }

    private void tune(){
        face.header("灵敏度",this::back);
        String[] detail={"减少日常误触","建议从这里开始","允许更小的动作"};
        for(int i=0;i<3;i++){
            int index=i;
            Face.Row row=face.new Row(TUNE, MINT,LEVELS[i],detail[i],CHECK,()->{
                options.setNumber(Options.LEVEL,index);
                if(options.on(Options.FEEDBACK)) MotionInput.pulse(this);
                show(Page.MAIN);
            });
            row.select(i==options.level());
            if(Build.VERSION.SDK_INT>=30)row.setStateDescription(i==options.level()?"已选择":"未选择");
        }
        face.note("同时调整两种手势的灵敏度");
    }

    private static final class AppItem {
        final String pkg, label;
        final Drawable icon;
        AppItem(ResolveInfo app,PackageManager pm) {
            pkg=app.activityInfo.packageName;
            label=String.valueOf(app.loadLabel(pm));icon=app.loadIcon(pm);
        }
    }
    private void exclusions(){
        Face target=face;
        target.header("排除应用",this::back);
        TextView info=target.note("正在读取应用…");
        Set<String> selected=new HashSet<>(options.excluded());
        loader.execute(()->{
            PackageManager pm=getPackageManager();
            Intent q=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            ArrayList<AppItem> items=new ArrayList<>();
            Set<String> seen=new HashSet<>();
            for(ResolveInfo app:pm.queryIntentActivities(q,0)){
                if(Thread.currentThread().isInterrupted()) return;
                String pkg=app.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || pkg.equals("com.xiaomi.miwear.home") || !seen.add(pkg))continue;
                items.add(new AppItem(app,pm));
            }
            Collator sort=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
            items.sort((a,b)->{
                int order=Boolean.compare(selected.contains(b.pkg),selected.contains(a.pkg));
                if(order!=0)return order;
                if(a.pkg.equals(Options.WMP))return -1;
                if(b.pkg.equals(Options.WMP))return 1;
                return sort.compare(a.label,b.label);
            });
            runOnUiThread(()->{
                if(target!=face||isDestroyed())return;
                info.setText(getString(R.string.excluded_count,options.excluded().size()));
                for(AppItem app:items){
                    Face.Row row=target.new Row(0,MINT,app.label,null,CHECK,()->{});
                    row.icon.setImageDrawable(app.icon);
                    row.select(options.excluded().contains(app.pkg));
                    row.setOnClickListener(v->{
                        options.toggleExcluded(app.pkg);
                        row.select(options.excluded().contains(app.pkg));
                        info.setText(getString(R.string.excluded_count,options.excluded().size()));
                        if(options.on(Options.FEEDBACK))MotionInput.pulse(this);
                    });
                }
                if(items.isEmpty())info.setText("没有找到可选应用");
                target.note("腕返与小米桌面自动暂停\n更改已保存");
                target.note(RecentApp.granted(this)?"前台核对已开启。仅在亮屏时核对最近切到前台的应用，不保存使用记录。":"仅依赖窗口通知，部分应用切换可能漏判。");
            });
        });
    }

    private Gesture target=Gesture.SHAKE;
    private boolean finished;
    private Runnable countdown;
    private TextView instruction, message;
    private TrialDial dial;
    private long deadline;
    private String gestureName(Gesture gesture) {
        return gestureName(gesture,options.shakesOnly());
    }
    private String gestureName(Gesture gesture, boolean shakesOnly) {
        return switch(gesture){
            case TURN -> getString(R.string.turn_name);
            case SHAKE -> shakesOnly?"单晃":getString(R.string.shake_name);
            case DOUBLE_SHAKE -> "双晃";
            case NONE -> "未匹配动作";
        };
    }
    private int gestureIcon(Gesture gesture) {
        return switch(gesture){
            case TURN -> TURN_ICON;
            case SHAKE -> SHAKE_ICON;
            case DOUBLE_SHAKE -> DOUBLE_ICON;
            case NONE -> TEST;
        };
    }
    private String confirmationCount(){return getString(R.string.confirmed_count,options.confirmedCount());}
    private void confirmMenu(){
        face.header("手势确认",this::back);
        for (Gesture g:options.gestures()) {
            boolean pass=options.confirmed(g);
            String hint=options.shakesOnly()?(g==Gesture.SHAKE?"快速晃动手腕一次":"快速晃动手腕两次"):"点按开始";
            Face.Row r=face.new Row(gestureIcon(g),tint(g),gestureName(g),
                    pass?"已确认 · 可重试":hint,pass?CHECK:ARROW,()->{
                target=g;show(Page.TRIAL);
            });
            if(pass){
                r.select(true);
                if(Build.VERSION.SDK_INT>=30)r.setStateDescription("已确认");
            }
        }
        face.note("选择手势进行确认\n这里不会执行返回");
        if(!options.shakesOnly()&&options.sign()!=0){
            face.note("当前已限定翻腕起手方向。换手时可先恢复双向识别。");
            face.button("恢复双向识别",false,()->{options.setNumber(Options.SIGN,0);show(Page.CONFIRM);});
        }
        face.button("完成",true,this::back);
    }
    private void trial(){
        finished=false;
        face.header(gestureName(target),this::back);
        dial=new TrialDial(this,tint(target));
        face.put(dial,61,61,2);
        instruction=face.text("准备",17,WHITE,true);face.put(instruction,198,26,4);
        message=face.text("",13,DIM,false);face.put(message,194,21,1);
        if(resumed)beginPractice();
    }
    private void beginPractice(){
        if(finished||practice!=null)return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        instruction.setText("准备");
        message.setText("请保持亮屏");
        dial.set(TrialDial.SECONDS+1);
        practice=new MotionInput(this,"VERIFY_"+target.name(),(action,sign)->{
            boolean correct=action==target;
            String id=practice.lastMatchId;
            String message=correct?"识别成功":"识别为"+gestureName(action);
            trialResult(correct,message,id,sign);
            if(options.on(Options.FEEDBACK)) MotionInput.pulse(this);
            return correct?"PREVIEW":"OTHER_GESTURE";
        });
        practice.start(options.level(),options.sign(),options.trialProfile(target));
        if(!practice.hasGyro||!practice.hasAccel){
            trialResult(false,!practice.hasGyro?"陀螺仪不可用":"加速度计不可用",null,0);return;
        }
        deadline=android.os.SystemClock.elapsedRealtime()+400+1000L*TrialDial.SECONDS;
        countdown=new Runnable() {
            @Override public void run(){
                if(finished||!resumed||practice==null)return;
                long left=deadline-android.os.SystemClock.elapsedRealtime();
                if(left<=0){
                    trialResult(false,"还没识别到",null,0);return;
                }
                dial.set((int)((left+999)/1000));
                instruction.setText(target==Gesture.TURN?"向外翻，再向内回正":"快速来回晃动手腕");
                message.setText(target==Gesture.DOUBLE_SHAKE?"连续做两次，中间不停":"做一次即可");
                face.scroll.postDelayed(this,Math.min(1000,left));
            }
        };
        face.scroll.postDelayed(countdown,400);
    }
    private void trialResult(boolean match,String title,String id,int sign){
        finished=true;
        endPractice();
        dial.set(match?0:-1);
        instruction.setText(title);
        instruction.setTextColor(match?MINT:AMBER);
        message.setVisibility(View.GONE);
        if(match){
            face.button("确认识别正确",true,()->acceptTrial(id,sign,false));
            if(target==Gesture.TURN&&sign!=0&&options.sign()==0)
                face.button("确认并记住起手方向",false,()->acceptTrial(id,sign,true));
        } else if(id!=null){
            face.note("与所选动作不同");
        }
        face.button("再试一次",!match,()->show(Page.TRIAL));
        face.button("回到手势确认",false,()->show(Page.CONFIRM));
        if(match&&target==Gesture.TURN&&options.sign()==0)face.note("记住方向后，只识别同方向起手的翻腕。");
        if(!match)face.note(target==Gesture.DOUBLE_SHAKE?"保持同一方向，快速连晃两次。":"做一次完整动作。也可回首页调整灵敏度。");
        face.scroll.post(()->face.scroll.scrollTo(0,0));
    }
    private void acceptTrial(String id,int sign,boolean remember){
        if(remember)options.setNumber(Options.SIGN,sign);
        options.confirm(target);
        journal.confirm(id);
        show(Page.CONFIRM);
    }
    private void endPractice(){
        if(countdown!=null){face.scroll.removeCallbacks(countdown);countdown=null;}
        if(practice!=null){practice.stop();practice=null;}
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private int logPage;
    private static final int PAGE_SIZE=10;
    private Gesture fromCode(String code){
        return switch(LogFiles.gestureCode(code)){
            case "TURN" -> Gesture.TURN;
            case "SHAKE" -> Gesture.SHAKE;
            case "DOUBLE_SHAKE" -> Gesture.DOUBLE_SHAKE;
            default -> Gesture.NONE;
        };
    }
    private String gestureTitle(LogFiles.Item item) {
        return gestureName(fromCode(item.action),item.profile!=Profile.CLASSIC);
    }
    private String outcome(LogFiles.Item item) {
        return switch(item.outcome){
            case "ACCEPTED" -> "系统已接受请求";
            case "REJECTED" -> "系统未接受请求";
            case "DISABLED" -> "此手势已关闭";
            case "BLOCKED" -> "识别已暂停";
            case "SWITCH" -> "切换应用时已取消";
            case "COOLDOWN" -> "防重复触发";
            case "PREVIEW" -> "手势确认 · 未跳转";
            case "OTHER_GESTURE" -> "与所选手势不同";
            default -> switch(item.reason){
                case "COOLDOWN" -> "片段与冷却期重叠";
                case "PARTIAL" -> "检测到部分动作";
                case "DIRECTION" -> "含反向转动";
                default -> "未达到识别条件";
            };
        };
    }
    private String labelText(String label) {
        return switch(label) {
            case "TURN" -> "做了翻腕";
            case "SHAKE" -> "做了晃腕";
            case "DOUBLE_SHAKE" -> "做了双晃";
            case "RIGHT" -> "符合预期";
            case "FALSE" -> "无意触发";
            case "FAILED" -> "没有返回";
            default -> "未评价";
        };
    }
    private String clock(long time,boolean date){
        return new java.text.SimpleDateFormat(date?"MM/dd HH:mm:ss":"HH:mm:ss",Locale.CHINA)
                .format(new java.util.Date(time));
    }
    private void logs(){
        Face target=face;
        target.header("动作日志",this::back);
        Face.Row master=target.new Row(HISTORY,AMBER,"本机记录","仅保留近期片段",SWITCH,()->{});
        master.select(journal.enabled());
        master.setOnClickListener(v->{
            options.toggle(Options.LOGS);master.select(journal.enabled());
        });
        TextView summary=target.note("正在读取…");
        journal.load(items->{
            if(target!=face||isDestroyed())return;
            if(items==null){summary.setText("读取失败，请重试");return;}
            if(journal.failed())target.note("上次日志操作未完成");
            int rated=0;
            for(LogFiles.Item i:items)if(!i.label.equals("UNRATED"))rated++;
            logPage=Math.min(logPage,Math.max(0,(items.size()-1)/PAGE_SIZE));
            int start=logPage*PAGE_SIZE;
            summary.setText(items.isEmpty()?"暂无动作片段":getString(R.string.log_summary,items.size(),rated));
            if(logPage>0) target.button("较新的记录",false,()->pageLogs(-1));
            for(int n=start;n<Math.min(start+PAGE_SIZE,items.size());n++){
                LogFiles.Item item=items.get(n);
                Gesture gesture=fromCode(item.action);
                String sub=clock(item.time,false)+"  "+(item.label.equals("UNRATED")?
                        (item.mode.equals("GLOBAL")?"日常":"确认"):labelText(item.label));
                target.new Row(gestureIcon(gesture),gesture==Gesture.NONE?DIM:tint(gesture),gestureTitle(item),sub,ARROW,
                        ()->{selectedLog=item;show(Page.DETAIL);});
            }
            if(start+PAGE_SIZE<items.size())target.button("更早的记录",false,()->pageLogs(1));
            if(items.isEmpty())target.button("去确认手势",true,()->show(Page.CONFIRM));
            target.note("点记录即可反馈。未匹配可能只是日常活动。");
            target.note("每段最多约 3.5 秒，仅存手表。最多 120 条或 2 MiB，优先保留已评价记录。");
            TextView clear=target.button("清空日志",false,()->{});
            clear.setOnClickListener(v->{
                clear.setText("再点一次确认清空");clear.setTextColor(AMBER);
                clear.setOnClickListener(w->{
                    clear.setEnabled(false);
                    journal.clear(()->{if(target==face&&!isDestroyed()){selectedLog=null;logPage=0;target.scroll.scrollTo(0,0);show(Page.LOGS);}});
                });
            });
            target.scroll.post(()->target.scroll.scrollTo(0,logY));
        });
    }
    private void pageLogs(int change) {
        logPage+=change;
        face.scroll.scrollTo(0,0);show(Page.LOGS);
    }
    private void feedback(String label,String code) {
        Face target=face;
        TextView b=face.button(label,selectedLog.label.equals(code),()->journal.label(selectedLog,code,()->{
            if(target==face&&!isDestroyed()){
                if(options.on(Options.FEEDBACK)&&!journal.failed())MotionInput.pulse(this);
                show(Page.LOGS);
            }
        }));
        if(code.equals("FALSE")&&!selectedLog.label.equals(code))b.setTextColor(AMBER);
    }
    private void details(){
        LogFiles.Item item=selectedLog;
        face.header(gestureTitle(item),this::back);
        face.note(clock(item.time,true)+"  "+(item.mode.equals("GLOBAL")?"日常":"确认")+"\n"+outcome(item));
        if(item.mode.startsWith("VERIFY_")) face.note("目标 · "+gestureName(fromCode(item.mode.substring(7)),item.profile!=Profile.CLASSIC));
        if(item.destination.equals("HOME")||item.destination.equals("BACK")) face.note("当时绑定 · "+destination(Binding.valueOf(item.destination)));
        boolean none=item.action.equals("NONE");
        if(!none)feedback("识别正确","RIGHT");
        feedback(none?"只是日常动作":"误触了","FALSE");
        if(item.profile==Profile.CLASSIC){
            if(!item.action.equals("TURN"))feedback("我做的是翻腕","TURN");
            if(!item.action.equals("SHAKE"))feedback("我做的是晃腕","SHAKE");
        } else {
            if(!item.action.equals("SHAKE"))feedback("我做的是单晃","SHAKE");
            if(!item.action.equals("DOUBLE_SHAKE"))feedback("我做的是双晃","DOUBLE_SHAKE");
        }
        if(!none&&item.mode.equals("GLOBAL"))feedback("动作对但没返回","FAILED");
        if(!item.label.equals("UNRATED"))feedback("撤销反馈","UNRATED");
        face.note(LEVELS[item.level]+"灵敏度 · "+item.samples+" 个采样点\n可随时更正反馈");
    }
}
