package dev.vladon.vesna.launcher.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.service.wallpaper.WallpaperService;
import android.view.MotionEvent;
import android.view.SurfaceHolder;

import java.util.ArrayList;
import java.util.UUID;

/** Uses only framework classes because the test APK also runs outside instrumentation. */
public class TestWallpaperServiceBase extends WallpaperService {
    public static final String BEGIN = "dev.vladon.vesna.launcher.test.wallpaper.BEGIN";
    public static final String END = "dev.vladon.vesna.launcher.test.wallpaper.END";
    public static final String STATUS = "dev.vladon.vesna.launcher.test.wallpaper.STATUS";
    public static final String STATUS_PERMISSION = "dev.vladon.vesna.launcher.permission.TEST_WALLPAPER_STATUS";
    public static final String NONCE = "nonce";
    public static final String TARGET = "target";
    public static final String SESSION = "session";
    public static final String SEQUENCE = "sequence";
    public static final String TOUCHES = "touches";
    public static final String FRAMES = "frames";
    public static final String ENGINES = "engines";
    public static final String VISIBLE = "visible";
    public static final String SET_FRAME = "dev.vladon.vesna.launcher.test.wallpaper.SET_FRAME";
    public static final String FRAME_REQUEST = "frame_request";
    public static final String FRAME_COLOR = "frame_color";
    public static final int CYAN = 1;
    public static final int PINK = -1;
    public static final int ANIMATED = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<TestEngine> engines = new ArrayList<>();
    private final String session = UUID.randomUUID().toString();
    private String nonce;
    private String target;
    private int frameColor;
    private String frameRequest;
    private String renderedRequest;
    private int renderedColor;
    private int touches;
    private long sequence;
    private long frames;
    private boolean receiverRegistered;

    private final BroadcastReceiver control = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Build.VERSION.SDK_INT < 34
                    || (!BEGIN.equals(intent.getAction()) && !END.equals(intent.getAction())
                    && !SET_FRAME.equals(intent.getAction()))) return;
            String requestedTarget = intent.getStringExtra(TARGET);
            String requestedNonce = intent.getStringExtra(NONCE);
            String testPackage = getPackageName();
            if (!testPackage.endsWith(".test") || requestedNonce == null || requestedNonce.isEmpty()
                    || !testPackage.substring(0, testPackage.length() - 5).equals(requestedTarget)) return;
            try {
                PackageManager pm = getPackageManager();
                int uid = pm.getApplicationInfo(requestedTarget, 0).uid;
                if (uid != getSentFromUid()
                        || pm.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) return;
            } catch (PackageManager.NameNotFoundException e) {
                return;
            }
            if (SET_FRAME.equals(intent.getAction())) {
                String request = intent.getStringExtra(FRAME_REQUEST);
                int color = intent.getIntExtra(FRAME_COLOR, Integer.MIN_VALUE);
                if (!requestedNonce.equals(nonce) || request == null || request.isEmpty()
                        || (color != CYAN && color != PINK && color != ANIMATED)) return;
                frameColor = color;
                frameRequest = request;
                if (color == ANIMATED) {
                    renderedRequest = null;
                    renderedColor = ANIMATED;
                }
                for (TestEngine engine : engines) {
                    if (!engine.isPreview()) engine.scheduleDraw();
                }
                return;
            }
            if (END.equals(intent.getAction())) {
                if (requestedNonce.equals(nonce)) {
                    target = null;
                    nonce = null;
                    resetFrameControl();
                }
                return;
            }
            if (requestedNonce.equals(nonce)) { publish(); return; }
            target = requestedTarget;
            nonce = requestedNonce;
            touches = 0;
            resetFrameControl();
            publish();
        }
    };

    private void resetFrameControl() {
        frameColor = ANIMATED;
        frameRequest = null;
        renderedRequest = null;
        renderedColor = ANIMATED;
        for (TestEngine engine : engines) {
            if (!engine.isPreview()) engine.scheduleDraw();
        }
    }

    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            publish();
            handler.postDelayed(this, 250);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 34) {
            IntentFilter filter = new IntentFilter(BEGIN);
            filter.addAction(END);
            filter.addAction(SET_FRAME);
            registerReceiver(control, filter, Context.RECEIVER_EXPORTED);
            receiverRegistered = true;
        }
        handler.post(heartbeat);
    }

    @Override public Engine onCreateEngine() {
        TestEngine engine = new TestEngine();
        engines.add(engine);
        return engine;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(heartbeat);
        if (receiverRegistered) unregisterReceiver(control);
        super.onDestroy();
    }

    private void publish() {
        if (target == null || nonce == null) return;
        boolean visible = false;
        int activeEngines = 0;
        for (TestEngine engine : engines) {
            if (!engine.isPreview()) {
                activeEngines++;
                visible |= engine.visible && engine.surfaceReady;
            }
        }
        Intent status = new Intent(STATUS).setPackage(target);
        status.putExtra(NONCE, nonce);
        status.putExtra(SESSION, session);
        status.putExtra(SEQUENCE, ++sequence);
        status.putExtra(TOUCHES, touches);
        status.putExtra(FRAMES, frames);
        status.putExtra(ENGINES, activeEngines);
        status.putExtra(VISIBLE, visible);
        status.putExtra(FRAME_REQUEST, renderedRequest);
        status.putExtra(FRAME_COLOR, renderedColor);
        sendBroadcast(status);
    }

    private final class TestEngine extends Engine {
        private boolean visible;
        private boolean surfaceReady;
        private boolean cyan;
        private final Runnable draw = new Runnable() {
            @Override public void run() {
                if (!visible || !surfaceReady) return;
                SurfaceHolder holder = getSurfaceHolder();
                Canvas canvas = holder.lockCanvas();
                if (canvas != null) {
                    boolean fixed = !isPreview() && frameColor != ANIMATED;
                    int color = frameColor;
                    String request = frameRequest;
                    try {
                        if (fixed) {
                            canvas.drawColor(color == CYAN ? Color.rgb(0, 240, 240) : Color.rgb(240, 0, 200));
                        } else {
                            canvas.drawColor(cyan ? Color.rgb(0, 240, 240) : Color.rgb(240, 0, 200));
                            cyan = !cyan;
                        }
                    } finally {
                        holder.unlockCanvasAndPost(canvas);
                    }
                    if (!isPreview()) {
                        frames++;
                        if (fixed && request != null && !request.equals(renderedRequest)) {
                            renderedRequest = request;
                            renderedColor = color;
                            publish();
                        }
                    }
                }
                handler.postDelayed(this, 500);
            }
        };

        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            setTouchEventsEnabled(true);
        }

        @Override public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            surfaceReady = true;
            scheduleDraw();
            publish();
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            surfaceReady = false;
            handler.removeCallbacks(draw);
            super.onSurfaceDestroyed(holder);
            publish();
        }

        @Override public void onVisibilityChanged(boolean nowVisible) {
            visible = nowVisible;
            scheduleDraw();
            publish();
        }

        @Override public void onTouchEvent(MotionEvent event) {
            touches++;
            publish();
            super.onTouchEvent(event);
        }

        @Override public void onDestroy() {
            handler.removeCallbacks(draw);
            engines.remove(this);
            super.onDestroy();
            publish();
        }

        private void scheduleDraw() {
            handler.removeCallbacks(draw);
            if (visible && surfaceReady) handler.post(draw);
        }
    }
}
