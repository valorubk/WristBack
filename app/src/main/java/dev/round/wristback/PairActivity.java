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
    private enum Field { CODE, PAIR_PORT, CONNECT_PORT }
    private enum Step { INPUT, MISSING, CONFIRM, PAIR, CONNECT, WRITE, FINISHED }
    private static final int DISCOVERY_MS = 45_000, INPUT_MS = 120_000, OP_MS = 25_000;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final char[] code = new char[6];
    private Face face;
    private Step step;
    private LocalPorts discovery;
    private int pairingPort, connectionPort, generation;
    private volatile long deadline;
    private boolean started;
    private volatile boolean closed;
    private PairSession session;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT < 30 || !ServiceActivation.PACKAGE.equals(getPackageName())) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::cancel);
        keypad(Field.CODE);
        limit(INPUT_MS);
        discover();
    }

    private void discover() {
        if (discovery != null) discovery.close();
        int token = ++generation;
        discovery = new LocalPorts(this, (pairing, port) -> {
            if (token != generation || closed || started) return;
            if (pairing) {
                if (pairingPort == 0 && port != connectionPort) pairingPort = port;
                if (step == Step.MISSING && pairingPort != 0) review();
            } else if (connectionPort == 0 && port != pairingPort) {
                // A watch can advertise stale connection ports. Never pre-connect to a pairing port.
                worker.execute(() -> {
                    try (Socket test = new Socket()) {
                        test.connect(new InetSocketAddress(PairSession.LOOPBACK, port), 1500);
                        ui.post(() -> {
                            if (closed || started || token != generation || connectionPort != 0
                                    || pairingPort == port) return;
                            connectionPort = port;
                            if (step == Step.MISSING && pairingPort != 0) review();
                        });
                    } catch (Exception ignored) { /* Manual port entry stays available. */ }
                });
            }
        });
        discovery.start(DISCOVERY_MS);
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
        if (discovery != null) discovery.close();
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
                            if (value==0 || value==(field==Field.PAIR_PORT ? connectionPort : pairingPort)) {
                                display.setText("请核对端口");
                                return;
                            }
                            if (field==Field.PAIR_PORT) pairingPort=value;
                            else connectionPort=value;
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
        if (closed || started) return;
        boolean needPair = pairingPort==0;
        if (needPair || connectionPort==0) {
            page(Step.MISSING);
            face.header(needPair ? "未发现配对端口" : "未发现连接端口", this::cancel);
            face.note(needPair ? "配对弹窗若已关闭，请重新取码。弹窗仍在时可填写配对端口。"
                    : "请填无线调试首页地址最后的端口号，和配对端口不同。");
            face.button("手动填写端口", true, () -> keypad(needPair ? Field.PAIR_PORT : Field.CONNECT_PORT));
            face.button("重新查找", false, () -> {
                discover();
                face.note("正在查找本机端口…");
            });
            face.button("取消", false, this::cancel);
            return;
        }
        page(Step.CONFIRM);
        face.header("配对并启用？", this::cancel);
        face.note("调试权限可更改系统。仅启用腕返无障碍，用于返回和回主页。保留其他服务。");
        face.button("启用无障碍", true, this::pair);
        face.button("取消", false, this::cancel);
        face.note("完成后移除 WristBack-Setup 配对并关闭无线调试。");
    }

    private void progress(Step next, String title) {
        page(next);
        limit(OP_MS);
        face.header(title, null);
        if (next != Step.WRITE) face.button("取消", false, this::cancel);
        face.note("仅连接本机，不保存配对码。");
    }

    private void pair() {
        if (started || step!=Step.CONFIRM || !active()) return;
        started = true;
        discovery.close();
        String pin = new String(code);
        Arrays.fill(code,'\0');
        progress(Step.PAIR, "正在配对");
        worker.execute(() -> {
            try {
                session = new PairSession();
                if (!active() || !session.pair(pairingPort, pin)) throw new IllegalStateException();
                ui.post(this::connect);
            } catch (Exception | LinkageError e) {
                failed("配对未完成", "请重新取码，确认弹窗仍然有效。也可用电脑启用。");
            }
        });
    }

    private void connect() {
        if (!active()) return;
        progress(Step.CONNECT, "正在连接本机");
        worker.execute(() -> {
            try {
                if (!active() || !session.connect(connectionPort)) throw new IllegalStateException();
                ui.post(this::enable);
            } catch (Exception | LinkageError e) {
                failed("已配对，连接失败", "检查无线调试是否已关闭或连接端口已更换。");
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
            if (listed) ui.post(() -> closeScreen(RESULT_OK));
            else failed("请核对服务状态", "无法确认是否已启用。回腕返查看连接状态，请勿反复配对。");
        });
    }

    private void failed(String title, String message) {
        if (session != null && step != Step.WRITE) session.close();
        ui.post(() -> {
            if (!active()) return;
            page(Step.FINISHED);
            limit(45_000);
            face.header(title, null);
            face.note(message);
            face.button("返回腕返", true, this::cancel);
            face.note("如已配对，请在无线调试里移除 WristBack-Setup。");
        });
    }
}
