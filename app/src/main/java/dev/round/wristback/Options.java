package dev.round.wristback;

import android.content.Context;
import dev.round.wristback.MotionDetector.Gesture;
import dev.round.wristback.MotionDetector.Profile;
import android.content.SharedPreferences;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class Options {
    static final String HIDE_RECENTS = "hideRecents";
    static final String WMP = "dev.round.taptempo";
    static final String TURN_HOLD = "turnHoldMillis";
    static final String TURN = "turn", SHAKE = "shake", FEEDBACK = "buzz", PAUSE = "pause",
            SIGN = "sign", LEVEL = "level", EXCLUDED = "excluded", LOGS = "logs";
    final SharedPreferences prefs;

    Options(Context c) {
        prefs = c.getSharedPreferences("wrist", Context.MODE_PRIVATE);
    }
    boolean hideRecents() { return prefs.getBoolean(HIDE_RECENTS, RecentsPolicy.DEFAULT_HIDDEN); }
    void hideRecents(boolean value) { prefs.edit().putBoolean(HIDE_RECENTS, value).apply(); }
    boolean on(String key) { return prefs.getBoolean(key, !PAUSE.equals(key)); }
    void toggle(String key) { prefs.edit().putBoolean(key, !on(key)).apply(); }
    int level() { return prefs.getInt(LEVEL, 1); }
    int sign() { return prefs.getInt(SIGN, 0); }
    int holdMillis() {
        int ms = prefs.getInt(TURN_HOLD, TurnGuard.DEFAULT_MS);
        return TurnGuard.validDuration(ms) ? ms : 0;
    }
    void setNumber(String key, int n) { prefs.edit().putInt(key, n).apply(); }
    private static final String SHAKES_ONLY="shakesOnly", DOUBLE="doubleShake";
    boolean shakesOnly() { return prefs.getBoolean(SHAKES_ONLY,false); }
    void setShakesOnly(boolean value) { prefs.edit().putBoolean(SHAKES_ONLY,value).apply(); }
    Gesture[] gestures(){
        return shakesOnly() ? new Gesture[]{Gesture.SHAKE, Gesture.DOUBLE_SHAKE}
                            : new Gesture[]{Gesture.TURN, Gesture.SHAKE};
    }
    private String key(Gesture gesture) {
        return switch(gesture){
            case TURN -> TURN;
            case SHAKE -> SHAKE;
            case DOUBLE_SHAKE -> DOUBLE;
            case NONE -> throw new IllegalArgumentException("No gesture");
        };
    }
    Binding binding(Gesture gesture) {
        String saved=prefs.getString(key(gesture)+"Binding",null);
        if(gesture==Gesture.DOUBLE_SHAKE && !"BACK".equals(saved) && !"HOME".equals(saved)) return null;
        return Binding.resolve(gesture==Gesture.TURN,saved);
    }
    void bind(Gesture gesture, Binding value) {
        SharedPreferences.Editor editor=prefs.edit().putString(key(gesture)+"Binding",value.name());
        if(gesture==Gesture.DOUBLE_SHAKE && binding(gesture)==null) editor.putBoolean(DOUBLE,true);
        editor.apply();
    }
    void unbindDouble() {
        prefs.edit().remove(DOUBLE+"Binding").remove(DOUBLE).apply();
    }
    boolean enabled(Gesture gesture) {
        return switch(gesture) {
            case TURN -> !shakesOnly() && on(TURN);
            case SHAKE -> on(SHAKE);
            case DOUBLE_SHAKE -> shakesOnly() && on(DOUBLE) && binding(gesture)!=null;
            case NONE -> false;
        };
    }
    void toggle(Gesture gesture) { toggle(key(gesture)); }
    boolean paused() {
        return on(PAUSE) || (!enabled(Gesture.SHAKE) && !enabled(shakesOnly()?Gesture.DOUBLE_SHAKE:Gesture.TURN));
    }
    Profile profile() {
        return Binding.profile(shakesOnly(),
                enabled(Gesture.SHAKE)?binding(Gesture.SHAKE):null,
                enabled(Gesture.DOUBLE_SHAKE)?binding(Gesture.DOUBLE_SHAKE):null);
    }
    Profile trialProfile(Gesture gesture) {
        return gesture==Gesture.DOUBLE_SHAKE ? Profile.PAIR : profile();
    }
    private String confirmedKey(Gesture gesture) {
        if(gesture==Gesture.SHAKE && shakesOnly()) return "singleConfirmed"+profile().name();
        return key(gesture)+"ConfirmedOnce";
    }
    boolean confirmed(Gesture gesture) {
        return prefs.getInt(confirmedKey(gesture),-1)==level()
                && (gesture!=Gesture.TURN || prefs.getInt("turnConfirmedSign",0)==sign());
    }
    void confirm(Gesture gesture) {
        SharedPreferences.Editor ed=prefs.edit().putInt(confirmedKey(gesture),level());
        if(gesture==Gesture.TURN)ed.putInt("turnConfirmedSign",sign());
        ed.apply();
    }
    int confirmedCount(){
        int count=0;
        for(Gesture g:gestures()) if(confirmed(g)) count++;
        return count;
    }
    Set<String> excluded() {
        return prefs.getStringSet(EXCLUDED, Collections.singleton(WMP));
    }
    void toggleExcluded(String pkg) {
        Set<String> copy = new HashSet<>(excluded());
        if (!copy.add(pkg)) copy.remove(pkg);
        prefs.edit().putStringSet(EXCLUDED, copy).apply();
    }
}
