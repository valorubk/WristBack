package dev.round.wristback;

import static dev.round.wristback.Face.*;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Private single-use screen. The :pairing process has no other components. */
public final class PairActivity extends Activity {
    static final String PAIR = "dev.round.wristback.PAIR";
    static final String RECONNECT = "dev.round.wristback.RECONNECT";
    static final String FORGET = "dev.round.wristback.FORGET";
    private enum Field { CODE, PAIR_PORT, CONNECT_PORT }
    private enum Step { INPUT, SEARCH, MISSING, CONFIRM, PAIR, CONNECT, WRITE, FORGET, FINISHED }
    private static final int RECOVERY_MS = 10_000, DISCOVERY_MS = 45_000, INPUT_MS = 120_000, OP_MS = 25_000;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final char[] code = new char[6];
    private Face face;
    private Step step;
    private LocalPorts discovery;
    private PairFlow flow;
    private boolean temporary;
    private volatile long deadline;
    private boolean started;
    private volatile boolean closed;
    private PairSession session;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null || Build.VERSION.SDK_INT < 30 || !ServiceActivation.PACKAGE.equals(getPackageName())) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::cancel);
        String action = getIntent().getAction();
        limit(INPUT_MS);
        if (FORGET.equals(action)) {
            confirmForget();
        } else if (PAIR.equals(action) || RECONNECT.equals(action)) {
            flow = new PairFlow(RECONNECT.equals(action));
            if (!flow.reconnect) keypad(Field.CODE);
            discover();
        } else cancel();
    }

    private void confirmForget() {
        page(Step.CONFIRM);
        face.header("忘记配对？", this::cancel);
        face.note("删除腕返保存的身份。现有服务和设置不变，下次表端配对要重新取码。");
        face.button("确认忘记", false, () -> {
            if (step != Step.CONFIRM || !active()) return;
            page(Step.FORGET);
            face.header("正在删除", null);
            limit(OP_MS);
            worker.execute(() -> {
                try {
                    if (!active()) return;
                    PairSession.forget(this);
                    result("本机已忘记", "请在系统无线调试的已配对设备中移除 WristBack。", RESULT_CANCELED);
                } catch (Exception e) {
                    result("删除未确认", "请检查本机记录，并在系统无线调试中移除 WristBack。", RESULT_CANCELED);
                }
            });
        });
        face.button("取消", true, this::cancel);
    }

    private void stopDiscovery() {
        if (discovery != null) discovery.close();
        if (flow != null) flow.stopDiscovery();
        ui.removeCallbacks(searchExpired);
    }

    private final Runnable searchExpired = () -> {
        if (!active() || step != Step.SEARCH) return;
        stopDiscovery();
        review();
    };

    private void discover() {
        stopDiscovery();
        if (!active()) return;
        int token = flow.beginDiscovery();
        if (flow.reconnect) {
            page(Step.SEARCH);
            face.header("免码恢复", this::cancel);
            face.note("正在查找本机无线调试端口。连接后只启用腕返，保留其他服务。");
            face.button("手动填写端口", false, () -> manualPort(false));
            face.button("取消", false, this::cancel);
            ui.postDelayed(searchExpired, RECOVERY_MS);
        }
        discovery = new LocalPorts(this, (pairing, port) -> {
            if (!active() || !flow.discovering(token)) return;
            if (pairing) {
                if (flow.discovered(token, true, port) && step == Step.MISSING) review();
            } else if (flow.connectionPort() == 0 && port != flow.pairingPort()) {
                // Ignore stale announcements. Only probe the watch's own connection service.
                worker.execute(() -> {
                    if (!active() || !flow.discovering(token)) return;
                    try (Socket test = new Socket()) {
                        test.connect(new InetSocketAddress(PairSession.LOOPBACK, port), 1500);
                        ui.post(() -> {
                            if (!active() || !flow.discovered(token, false, port)) return;
                            if (step == Step.SEARCH || step == Step.MISSING) review();
                        });
                    } catch (Exception ignored) { /* Manual port entry stays available. */ }
                });
            }
        });
        discovery.start(flow.reconnect ? RECOVERY_MS : DISCOVERY_MS, !flow.reconnect);
    }

    private void manualPort(boolean pairing) {
        stopDiscovery();
        keypad(pairing ? Field.PAIR_PORT : Field.CONNECT_PORT);
    }

    private void limit(int ms) {
        deadline = SystemClock.elapsedRealtime() + ms;
        ui.removeCallbacks(expire);
        ui.postDelayed(expire, ms);
    }
    private final Runnable expire = this::cancel;
    private boolean active() { return !closed && SystemClock.elapsedRealtime() < deadline; }
    private void cancel() { closeScreen(RESULT_CANCELED); }

    private void closeScreen(int result) {
        if (closed) return;
        closed = true;
        Arrays.fill(code, '\0');
        stopDiscovery();
        if (flow != null) flow.close();
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        setResult(result);
        finish();
        // The ADB library caches its TLS context. End only our disposable process,
        // including a socket that has become stuck in a blocking read.
        if (started) ui.postDelayed(this::endPairingProcess, 300);
    }
    private void endPairingProcess() {
        if (Build.VERSION.SDK_INT >= 28 && (getPackageName() + ":pairing")
                .equals(android.app.Application.getProcessName())) Process.killProcess(Process.myPid());
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { cancel(); }
    @Override protected void onPause() {
        if (!closed) cancel();
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (!closed) cancel();
        super.onDestroy();
        if (started) endPairingProcess();
    }

    private void page(Step next) {
        step = next;
        face = new Face(this);
        face.scroll.setFilterTouchesWhenObscured(true);
        setContentView(face.scroll);
    }
    private void keypad(Field field) {
        page(Step.INPUT);
        String label = switch(field) {
            case CODE -> "六位配对码";
            case PAIR_PORT -> "配对端口";
            case CONNECT_PORT -> "连接端口";
        };
        // Fixed keyboard. Avoid the scaling applied to scrolling list cells near the rim.
        LinearLayout root = face.box(true);
        root.setFilterTouchesWhenObscured(true);
        TextView display = face.text(label, 14, MINT, true);
        display.setSaveEnabled(false);
        root.addView(display, face.d(148), face.d(32));
        StringBuilder port = new StringBuilder(5);
        int[] count = {0};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = face.box(false);
            row.setGravity(Gravity.CENTER);
            root.addView(row, face.d(174), face.d(41));
            for (int col = 0; col < 3; col++) {
                int k = r*3 + col;
                String s = k==9 ? "⌫" : k==10 ? "0" : k==11 ? "✓" : String.valueOf(k+1);
                TextView key = face.text(s, 18, k==11 ? 0xff07271f : WHITE, true);
                if (k==9 || k==11) key.setContentDescription(k==9 ? "删除" : "确认");
                face.background(key, k==11 ? MINT : ROW, 24);
                var lp = new LinearLayout.LayoutParams(face.d(50), face.d(38));
                lp.setMargins(face.d(2), 0, face.d(2), 0);
                row.addView(key,lp);
                key.setOnClickListener(v -> {
                    if (!active()) { cancel(); return; }
                    if (k==11) {
                        if (field==Field.CODE) {
                            if (count[0]==6) review();
                            else display.setText("请输满六位");
                        } else {
                            int value = LocalPorts.port(port.toString());
                            if (!flow.manual(field==Field.PAIR_PORT, value)) {
                                display.setText("请核对端口");
                                return;
                            }
                            review();
                        }
                        return;
                    }
                    if (field==Field.CODE) {
                        if (k==9 && count[0]>0) code[--count[0]]='\0';
                        else if (k!=9 && count[0]<6) code[count[0]++]=s.charAt(0);
                        display.setText(count[0]==0 ? label : "● ● ● ● ● ●".substring(0,count[0]*2-1));
                    } else {
                        if (k==9 && port.length()>0) port.deleteCharAt(port.length()-1);
                        else if (k!=9 && port.length()<5) port.append(s);
                        display.setText(port.length()==0 ? label : port.toString());
                    }
                });
            }
        }
        root.setPadding(0,0,0,face.d(10));
        setContentView(root);
    }

    private void review() {
        if (!active() || started) return;
        if (!flow.ready()) {
            boolean needPair = !flow.reconnect && flow.pairingPort() == 0;
            page(Step.MISSING);
            face.header(needPair ? "缺少配对端口" : "缺少连接端口", this::cancel);
            if (flow.reconnect) {
                face.note("已保留本机配对。请连上可信 WLAN，再打开无线调试，无需取码。");
                face.button("重新查找", true, this::discover);
                face.note("可填无线调试首页的连接端口。无 WLAN 时请返回腕返，尝试系统无障碍菜单。");
            } else {
                face.note(needPair ? "配对弹窗若已关闭，请重新取码。弹窗仍在时可填写配对端口。"
                        : "请填无线调试首页地址最后的端口号，和配对端口不同。");
            }
            face.button("手动填写端口", !flow.reconnect, () -> manualPort(needPair));
            if (!flow.reconnect) face.button("重新查找", false, () -> {
                discover();
                review();
                face.note("正在查找本机端口…");
            });
            face.button("返回腕返", false, this::cancel);
            return;
        }
        stopDiscovery();
        if (flow.reconnect) {
            startOperation();
            return;
        }
        page(Step.CONFIRM);
        face.header("配对并启用？", this::cancel);
        face.note("调试可更改系统。仅启用腕返的返回和主页功能，保留其他服务。");
        face.note("配对成功后加密保存身份，下次免码。可在腕返中忘记。");
        face.button("配对并启用", true, this::startOperation);
        face.button("取消", false, this::cancel);
        face.note("仅在可信网络使用，完成后请关闭无线调试。");
    }

    private void progress(Step next, String title) {
        page(next);
        limit(OP_MS);
        face.header(title, null);
        if (next != Step.WRITE) face.button("取消", false, this::cancel);
        face.note("仅连接本机，不保存配对码。");
    }

    private void startOperation() {
        if (!active() || (!flow.reconnect && step != Step.CONFIRM) || !flow.beginOperation()) return;
        started = true;
        if (flow.reconnect) {
            connect();
            return;
        }
        String pin = new String(code);
        Arrays.fill(code,'\0');
        progress(Step.PAIR, "正在配对");
        worker.execute(() -> {
            try {
                session = new PairSession();
                if (!active() || !session.pair(flow.pairingPort(), pin)) throw new IllegalStateException();
            } catch (Exception | LinkageError e) {
                failed("配对未完成", "请重新取码，确认弹窗仍然有效。也可用电脑启用。");
                return;
            }
            if (!active()) return;
            try {
                session.remember(this);
            } catch (Exception | LinkageError e) {
                temporary = true;
            }
            if (active()) ui.post(this::connect);
        });
    }

    private void connect() {
        if (!active()) return;
        progress(Step.CONNECT, "正在连接本机");
        worker.execute(() -> {
            if (!active()) return;
            if (flow.reconnect) {
                try {
                    session = PairSession.restore(this);
                } catch (Exception | LinkageError e) {
                    failed("配对无法读取", "解锁手表后再试。若仍无法恢复，请回无障碍服务页选择重新配对。");
                    return;
                }
            }
            try {
                if (!active() || !session.connect(flow.connectionPort())) throw new IllegalStateException();
                ui.post(this::enable);
            } catch (Exception | LinkageError e) {
                failed("未能连接本机", "请检查 WLAN、无线调试和连接端口。若系统已移除 WristBack，请返回重新配对。");
            }
        });
    }

    private void enable() {
        if (!active()) return;
        progress(Step.WRITE, "正在启用腕返");
        worker.execute(() -> {
            boolean listed = false;
            try { listed = active() && session.enableWristBack(); }
            catch (Exception | LinkageError ignored) { /* No automatic retry. */ }
            finally { session.close(); }
            if (!listed) {
                result("请核对服务状态", "无法确认是否已启用。回腕返查看连接状态，请勿反复配对。", RESULT_CANCELED);
            } else if (temporary) {
                result("已列入名单", "回腕返查看服务是否已连接。", RESULT_OK);
            } else {
                ui.post(() -> { if (active()) closeScreen(RESULT_OK); });
            }
        });
    }

    private void failed(String title, String message) {
        if (session != null) session.close();
        result(title, message, RESULT_CANCELED);
    }

    private void result(String title, String message, int resultCode) {
        ui.post(() -> {
            if (!active()) return;
            page(Step.FINISHED);
            limit(45_000);
            face.header(title, null);
            if (temporary) face.note("新身份未能安全保存，仅限本次使用。请在系统中移除本次配对。");
            face.note(message);
            face.button("返回腕返", true, () -> closeScreen(resultCode));
        });
    }
}
