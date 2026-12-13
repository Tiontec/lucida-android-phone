package com.lucida.camera;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Vibrator;
import android.util.Size;
import android.util.SizeF;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 360° 全景拍摄（3.6.0，水平一圈）。流程：
 *   1) 手机竖直握稳，对准起点，点快门拍第一张（这一刻把曝光和白平衡锁住，后面每张都一致）；
 *   2) 按提示慢慢原地转一圈：屏幕上有 12 个圆圈（每 30° 一个），对准一个并保持稳定，会自动拍下一张；
 *   3) 拍满 12 张自动拼接（也可以随时点「完成」，没拍到的地方会用周围的颜色填上）；拼好后存进 360° 全景列表并打开查看。
 * 每张照片的朝向来自手机的陀螺仪（游戏旋转矢量，不受磁场影响），相机视角来自相机参数（焦距 + 传感器尺寸）。
 * 坐标约定与网页版一致：相机朝 −z、x 向右、y 向上；世界坐标 = (x 右, y 上, −z 前)，由安卓的东-北-天坐标换算（x, z, −y）。
 */
public class PanoCaptureActivity extends Activity implements SensorEventListener, TextureView.SurfaceTextureListener {
    static final String EXTRA_ID = "id";
    private static final int STEPS = 12;                       // 水平一圈拍几张（每 30° 一张）
    private static final double ALIGN_DEG = 4.0, SPEED_DEG_S = 10.0;
    private static final long STEADY_MS = 450;
    private static final int KEEP_LONG = 1280;                 // 保存 / 拼接用的照片长边像素
    private static final int REQ_CAMERA = 801;

    /** 一张已拍好的照片（已转成竖直、缩到 KEEP_LONG） */
    private static final class ShotData {
        byte[] jpg; int w, h; float[] R; int target;
    }

    // 相机
    private CameraManager cm;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private CaptureRequest.Builder previewReq;
    private ImageReader reader;
    private HandlerThread bgThread;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Size jpegSize, prevSize;
    private int sensorOri = 90;
    private double fovLong = 67.0;
    private boolean fovKnown;
    private boolean lockAe, cameraReady, opening;

    // 传感器
    private SensorManager sm;
    private Sensor rotSensor;
    private final float[] curR = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    private boolean haveR;
    private float[] prevFwd;
    private long prevNs;
    private double speed;                                      // 度 / 秒

    // 状态
    private final boolean[] captured = new boolean[STEPS];
    private final List<ShotData> shots = new ArrayList<ShotData>();
    private double lon0;                                       // 第一张的朝向（经度，弧度）
    private boolean started, capturing, stitching, finishing;
    private long steadySince;
    private int steadyTarget = -1;
    private float[] pendingR;
    private int pendingTarget;

    // 界面
    private FrameLayout root, stage;
    private TextureView tv;
    private Overlay overlay;
    private TextView hud, count, undo, done;
    private View shutter;
    private int insetTop, insetBottom;

    // ───────────────────────── 生命周期 ─────────────────────────

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        rotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (rotSensor == null) rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        buildUi();
        if (rotSensor == null) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("无法拍摄")
                    .setMessage("这台手机没有可用的陀螺仪（旋转矢量传感器），无法引导拍摄全景。仍可导入全景图查看。")
                    .setPositiveButton("好", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) { finish(); }
                    }).setCancelable(false).show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        startBg();
        if (rotSensor != null) sm.registerListener(this, rotSensor, SensorManager.SENSOR_DELAY_GAME);
        if (tv.isAvailable()) openCameraChecked();
    }

    @Override protected void onPause() {
        sm.unregisterListener(this);
        closeCamera();
        stopBg();
        super.onPause();
    }

    private void startBg() {
        if (bgThread != null) return;
        bgThread = new HandlerThread("pano-cam");
        bgThread.start();
        bg = new Handler(bgThread.getLooper());
    }

    private void stopBg() {
        if (bgThread == null) return;
        bgThread.quitSafely();
        try { bgThread.join(500); } catch (InterruptedException ignore) { }
        bgThread = null; bg = null;
    }

    @Override public void onBackPressed() {
        if (stitching) return;
        if (shots.size() > 0) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("放弃这次拍摄？")
                    .setMessage("已经拍了 " + shots.size() + " 张，退出后这些照片不会保留。")
                    .setNegativeButton("继续拍", null)
                    .setPositiveButton("放弃", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) { finish(); }
                    }).show();
            return;
        }
        super.onBackPressed();
    }

    // ───────────────────────── 界面 ─────────────────────────

    private int dp(float v) { return DualUi.dp(this, v); }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        stage = new FrameLayout(this);
        tv = new TextureView(this);
        tv.setSurfaceTextureListener(this);
        stage.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        overlay = new Overlay(this);
        stage.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        DualIcon back = new DualIcon(this, DualIcon.BACK);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onBackPressed(); } });
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.START);
        blp.leftMargin = dp(12); blp.topMargin = dp(10);
        back.setTag("back");
        root.addView(back, blp);

        hud = DualUi.label(this, "", 14, Color.WHITE);
        hud.setGravity(Gravity.CENTER);
        hud.setPadding(dp(14), dp(8), dp(14), dp(8));
        hud.setBackground(DualUi.round(0x99000000, 16, this));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hlp.topMargin = dp(66);
        hlp.leftMargin = dp(20); hlp.rightMargin = dp(20);
        root.addView(hud, hlp);

        // 底部：撤销 | 快门 | 完成
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(dp(16), dp(10), dp(16), dp(24));
        undo = pill("撤销");
        undo.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { undoLast(); } });
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(0, dp(44), 1f);
        bar.addView(undo, ul);
        FrameLayout sh = new FrameLayout(this);
        shutter = new View(this) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(4)); p.setColor(Color.WHITE);
                c.drawCircle(cx, cy, r - dp(3), p);
                p.setStyle(Paint.Style.FILL); p.setColor(started ? 0x66FFFFFF : Color.WHITE);
                c.drawCircle(cx, cy, r - dp(10), p);
            }
        };
        shutter.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onShutter(); } });
        sh.addView(shutter, new FrameLayout.LayoutParams(dp(74), dp(74)));
        count = DualUi.label(this, "", 13, 0xFF1B1500);
        count.setGravity(Gravity.CENTER);
        sh.addView(count, new FrameLayout.LayoutParams(dp(74), dp(74)));
        bar.addView(sh, new LinearLayout.LayoutParams(dp(74), dp(74)));
        done = pill("完成");
        done.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onDone(); } });
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, dp(44), 1f);
        bar.addView(done, dl);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                insetTop = in.getSystemWindowInsetTop(); insetBottom = in.getSystemWindowInsetBottom();
                View bk = root.findViewWithTag("back");
                if (bk != null) ((FrameLayout.LayoutParams) bk.getLayoutParams()).topMargin = dp(10) + insetTop;
                ((FrameLayout.LayoutParams) hud.getLayoutParams()).topMargin = dp(66) + insetTop;
                ((View) undo.getParent()).setPadding(dp(16), dp(10), dp(16), dp(24) + insetBottom);
                root.requestLayout();
                return in;
            }
        });
        root.requestApplyInsets();
        refreshUi();
    }

    private TextView pill(String t) {
        TextView v = DualUi.label(this, t, 15, Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setBackground(DualUi.round(0x66000000, 22, this));
        return v;
    }

    private void refreshUi() {
        int n = shots.size();
        count.setText(started ? (n + "/" + STEPS) : "");
        undo.setAlpha(n > 0 && !capturing && !stitching ? 1f : 0.35f);
        done.setAlpha(n >= 3 && !capturing && !stitching ? 1f : 0.35f);
        shutter.invalidate();
        if (!started) hud.setText(haveR ? "手机竖直握稳，对准起点，点快门拍第一张\n（当前俯仰 " + Math.round(pitchDeg()) + "°，尽量接近 0°）" : "正在读取陀螺仪…");
        overlay.invalidate();
    }

    private double pitchDeg() {
        double fy = -curR[5];
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, fy))));
    }

    // ───────────────────────── 传感器 ─────────────────────────

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    @Override public void onSensorChanged(SensorEvent e) {
        float[] r = new float[9];
        SensorManager.getRotationMatrixFromVector(r, e.values);                    // 设备 → 东北天（按行）
        // 换成网页版的世界坐标：(x, y, z) → (x, z, −y)；即第 1 行取东北天的第 3 行，第 2 行取第 2 行的相反数
        final float[] v = {r[0], r[1], r[2], r[6], r[7], r[8], -r[3], -r[4], -r[5]};
        System.arraycopy(v, 0, curR, 0, 9);
        float[] f = {-v[2], -v[5], -v[8]};
        long now = e.timestamp;
        if (prevFwd != null && prevNs > 0) {
            double dot = Math.max(-1, Math.min(1, f[0] * prevFwd[0] + f[1] * prevFwd[1] + f[2] * prevFwd[2]));
            double dt = (now - prevNs) / 1e9;
            if (dt > 1e-4) speed = speed * 0.7 + 0.3 * (Math.toDegrees(Math.acos(dot)) / dt);
        }
        prevFwd = f; prevNs = now;
        boolean first = !haveR;
        haveR = true;
        if (started && !capturing && !stitching && cameraReady) checkAlign(f);
        if (first || !started) refreshUi(); else overlay.invalidate();
    }

    /** 离当前镜头方向最近的、还没拍的目标；对准并稳定够久就自动拍 */
    private void checkAlign(float[] f) {
        int best = -1; double bestAng = 1e9;
        for (int k = 0; k < STEPS; k++) {
            if (captured[k]) continue;
            double lam = lon0 + k * 2 * Math.PI / STEPS;
            double dot = f[0] * Math.sin(lam) + f[2] * -Math.cos(lam);
            double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
            if (ang < bestAng) { bestAng = ang; best = k; }
        }
        long now = System.currentTimeMillis();
        if (best >= 0 && bestAng < ALIGN_DEG && speed < SPEED_DEG_S) {
            if (steadyTarget != best) { steadyTarget = best; steadySince = now; }
            overlay.setProgress(best, Math.min(1f, (now - steadySince) / (float) STEADY_MS));
            if (now - steadySince >= STEADY_MS) { steadyTarget = -1; capture(best); }
        } else {
            steadyTarget = -1;
            overlay.setProgress(-1, 0f);
        }
        updateHud(f, best, bestAng);
    }

    private void updateHud(float[] f, int best, double ang) {
        if (best < 0) { hud.setText("这一圈已经拍满，点「完成」拼接"); return; }
        double lam = lon0 + best * 2 * Math.PI / STEPS, cur = Math.atan2(f[0], -f[2]);
        double d = Math.toDegrees(lam - cur);
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        String dir = Math.abs(d) < ALIGN_DEG ? "保持稳定…" : (d > 0 ? "向右转 " + Math.round(Math.abs(d)) + "°" : "向左转 " + Math.round(Math.abs(d)) + "°");
        double p = pitchDeg();
        String tilt = Math.abs(p) > 8 ? "\n手机请保持竖直、镜头朝水平方向（俯仰 " + Math.round(p) + "°）" : "";
        hud.setText("已拍 " + shots.size() + "/" + STEPS + " · " + dir + tilt);
    }

    // ───────────────────────── 相机 ─────────────────────────

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { if (rotSensor != null) openCameraChecked(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }

    private void openCameraChecked() {
        if (camera != null || opening) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        openCamera();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_CAMERA) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) openCamera();
        else { Toast.makeText(this, "没有相机权限，无法拍摄全景", Toast.LENGTH_LONG).show(); finish(); }
    }

    private String pickBackCamera() throws CameraAccessException {
        String fallback = null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                if (cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) == null) continue;
                return id;                                          // 第一个后置摄像头 = 主摄
            }
            if (fallback == null) fallback = id;
        }
        return fallback;
    }

    private void openCamera() {
        if (bg == null) startBg();
        opening = true;
        try {
            final String id = pickBackCamera();
            if (id == null) { fail("找不到后置摄像头"); return; }
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOri = so == null ? 90 : so;
            jpegSize = pickJpeg(map.getOutputSizes(ImageFormat.JPEG), cc);
            prevSize = pickPreview(map.getOutputSizes(SurfaceTexture.class), jpegSize);
            computeFov(cc);
            layoutStage();
            reader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader r) { onJpeg(r); }
            }, bg);
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { opening = false; camera = d; startPreview(); }
                @Override public void onDisconnected(CameraDevice d) { opening = false; d.close(); camera = null; cameraReady = false; }
                @Override public void onError(CameraDevice d, int err) { opening = false; d.close(); camera = null; cameraReady = false; failUi("相机出错（错误码 " + err + "）"); }
            }, bg);
        } catch (Exception e) {
            opening = false;
            fail("打开相机失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        } catch (Throwable t) {
            opening = false;
            fail("打开相机失败：" + t);
        }
    }

    private Size pickJpeg(Size[] sizes, CameraCharacteristics cc) {
        Size best = null;
        for (Size s : sizes) {
            double asp = s.getWidth() / (double) s.getHeight();
            long area = (long) s.getWidth() * s.getHeight();
            if (Math.abs(asp - 4.0 / 3.0) > 0.03 || area > 13_000_000L) continue;
            if (best == null || area > (long) best.getWidth() * best.getHeight()) best = s;
        }
        if (best == null) {
            for (Size s : sizes) {
                long area = (long) s.getWidth() * s.getHeight();
                if (area > 13_000_000L) continue;
                if (best == null || area > (long) best.getWidth() * best.getHeight()) best = s;
            }
        }
        return best != null ? best : sizes[sizes.length - 1];
    }

    private Size pickPreview(Size[] sizes, Size jpeg) {
        double asp = jpeg.getWidth() / (double) jpeg.getHeight();
        Size best = null;
        for (Size s : sizes) {
            if (Math.abs(s.getWidth() / (double) s.getHeight() - asp) > 0.03 || s.getWidth() > 1920) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best != null ? best : sizes[sizes.length - 1];
    }

    /** 长边视角 = 2·atan(照片长边对应的传感器物理长度 / (2·焦距))；读不到就用 67° */
    private void computeFov(CameraCharacteristics cc) {
        fovKnown = false; fovLong = 67.0;
        try {
            SizeF phys = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            Rect act = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            float[] fl = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (phys == null || act == null || fl == null || fl.length == 0 || fl[0] <= 0) return;
            double aw = act.width(), ah = act.height();
            double jw = jpegSize.getWidth(), jh = jpegSize.getHeight();
            double cw = Math.min(aw, ah * jw / jh);                // 照片宽度对应的传感器像素数（比例不同会被裁）
            double longPhys = phys.getWidth() * cw / aw;           // 毫米
            double fov = Math.toDegrees(2 * Math.atan(longPhys / (2 * fl[0])));
            if (fov > 30 && fov < 140) { fovLong = fov; fovKnown = true; }
        } catch (Throwable ignore) { }
    }

    /** 预览区域：竖屏下显示比例 = 照片短边 : 长边（3:4），按宽度铺满、上下居中 */
    private void layoutStage() {
        ui.post(new Runnable() { @Override public void run() {
            int sw = root.getWidth(), sh = root.getHeight();
            if (sw <= 0 || sh <= 0) return;
            double asp = prevSize.getHeight() / (double) prevSize.getWidth();       // 竖直显示：宽 / 高
            int w = sw, h = (int) Math.round(sw / asp);
            if (h > sh) { h = sh; w = (int) Math.round(sh * asp); }
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
            stage.setLayoutParams(lp);
        } });
    }

    private void startPreview() {
        try {
            SurfaceTexture st = tv.getSurfaceTexture();
            if (st == null) return;
            st.setDefaultBufferSize(prevSize.getWidth(), prevSize.getHeight());
            final Surface ps = new Surface(st);
            previewReq = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewReq.addTarget(ps);
            previewReq.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            camera.createCaptureSession(Arrays.asList(ps, reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try { s.setRepeatingRequest(previewReq.build(), null, bg); cameraReady = true; ui.post(new Runnable() { @Override public void run() { refreshUi(); } }); }
                    catch (Exception e) { failUi("预览失败：" + e.getMessage()); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { failUi("相机配置失败"); }
            }, bg);
        } catch (Exception e) {
            failUi("启动预览失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private void closeCamera() {
        cameraReady = false;
        try { if (session != null) session.close(); } catch (Throwable ignore) { }
        try { if (camera != null) camera.close(); } catch (Throwable ignore) { }
        try { if (reader != null) reader.close(); } catch (Throwable ignore) { }
        session = null; camera = null; reader = null; opening = false;
    }

    /** 锁定 / 解锁曝光与白平衡：第一张拍之前锁住，后面每张用同样的曝光 */
    private void setLocks(boolean lock) {
        lockAe = lock;
        if (previewReq == null || session == null) return;
        try {
            previewReq.set(CaptureRequest.CONTROL_AE_LOCK, lock);
            previewReq.set(CaptureRequest.CONTROL_AWB_LOCK, lock);
            session.setRepeatingRequest(previewReq.build(), null, bg);
        } catch (Throwable ignore) { }
    }

    private void fail(final String msg) { failUi(msg); }

    private void failUi(final String msg) {
        ui.post(new Runnable() { @Override public void run() {
            if (isFinishing()) return;
            new AlertDialog.Builder(PanoCaptureActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("无法拍摄").setMessage(msg)
                    .setPositiveButton("好", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) { finish(); }
                    }).setCancelable(false).show();
        } });
    }

    // ───────────────────────── 拍摄 ─────────────────────────

    private void onShutter() {
        if (started || capturing || stitching || !cameraReady || !haveR) return;
        started = true;
        double lam = Math.atan2(-curR[2], curR[8]);                // 第一张的朝向：f = (−R2, −R5, −R8)，lon = atan2(fx, −fz)
        lon0 = lam;
        setLocks(true);
        refreshUi();
        ui.postDelayed(new Runnable() { @Override public void run() { capture(0); } }, 200);   // 等锁定生效再拍
    }

    private void capture(int target) {
        if (capturing || stitching || !cameraReady || camera == null || session == null) return;
        capturing = true;
        pendingR = curR.clone();
        pendingTarget = target;
        try {
            CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.CONTROL_AE_LOCK, lockAe);
            b.set(CaptureRequest.CONTROL_AWB_LOCK, lockAe);
            b.set(CaptureRequest.JPEG_ORIENTATION, 0);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 92);
            session.capture(b.build(), null, bg);
        } catch (Exception e) {
            capturing = false;
            failUi("拍照失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    /** 在相机线程里：取出 JPEG → 转成竖直、缩小 → 存下来 */
    private void onJpeg(ImageReader r) {
        Image img = null;
        byte[] bytes = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            bytes = new byte[buf.remaining()];
            buf.get(bytes);
        } catch (Throwable t) { bytes = null; }
        finally { if (img != null) img.close(); }
        final float[] R = pendingR; final int target = pendingTarget;
        final ShotData sd = bytes == null ? null : makeShot(bytes, R, target);
        ui.post(new Runnable() { @Override public void run() {
            capturing = false;
            if (sd == null) { Toast.makeText(PanoCaptureActivity.this, "这一张没拍成，请再对准一次", Toast.LENGTH_SHORT).show(); refreshUi(); return; }
            shots.add(sd);
            captured[target] = true;
            overlay.setProgress(-1, 0f);
            try { Vibrator vb = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE); if (vb != null) vb.vibrate(30); } catch (Throwable ignore) { }
            refreshUi();
            if (shots.size() >= STEPS) onDone();
        } });
    }

    /** JPEG → 竖直（按传感器方向旋转）→ 缩到长边 KEEP_LONG → 重新压成 JPEG */
    private ShotData makeShot(byte[] jpg, float[] R, int target) {
        try {
            Bitmap bm = PanoStore.decode(jpg, Math.max(KEEP_LONG, 1600));
            if (bm == null) return null;
            if (bm.getWidth() > bm.getHeight() && sensorOri % 180 == 90) {          // 传感器是横着的：转成竖直；如果系统已经转过就不转
                Matrix m = new Matrix();
                m.postRotate(sensorOri);
                Bitmap rot = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                if (rot != bm) bm.recycle();
                bm = rot;
            }
            int longSide = Math.max(bm.getWidth(), bm.getHeight());
            if (longSide > KEEP_LONG) {
                float k = KEEP_LONG / (float) longSide;
                Bitmap sc = Bitmap.createScaledBitmap(bm, Math.max(2, Math.round(bm.getWidth() * k)), Math.max(2, Math.round(bm.getHeight() * k)), true);
                if (sc != bm) bm.recycle();
                bm = sc;
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 90, bo);
            ShotData sd = new ShotData();
            sd.jpg = bo.toByteArray(); sd.w = bm.getWidth(); sd.h = bm.getHeight(); sd.R = R; sd.target = target;
            bm.recycle();
            return sd;
        } catch (Throwable t) { return null; }
    }

    private void undoLast() {
        if (capturing || stitching || shots.isEmpty()) return;
        ShotData sd = shots.remove(shots.size() - 1);
        captured[sd.target] = false;
        if (shots.isEmpty()) { started = false; setLocks(false); }
        refreshUi();
    }

    private void onDone() {
        if (finishing || capturing || stitching || shots.size() < 3) {
            if (shots.size() < 3 && !stitching) Toast.makeText(this, "至少拍 3 张才能拼接", Toast.LENGTH_SHORT).show();
            return;
        }
        finishing = true;
        startStitch();
    }

    // ───────────────────────── 拼接 ─────────────────────────

    private volatile boolean cancelStitch;
    private AlertDialog progressDlg;
    private TextView progressText;

    private void startStitch() {
        stitching = true;
        cancelStitch = false;
        refreshUi();
        progressText = DualUi.label(this, "准备拼接…", 14, Color.WHITE);
        progressText.setPadding(dp(24), dp(16), dp(24), dp(8));
        progressDlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("正在拼接全景")
                .setView(progressText).setCancelable(false)
                .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { cancelStitch = true; }
                }).show();
        final List<ShotData> list = new ArrayList<ShotData>(shots);
        final double fov = fovLong;
        final boolean fovOk = fovKnown;
        final int outW = outputWidth();
        new Thread(new Runnable() { @Override public void run() { runStitch(list, fov, fovOk, outW); } }, "pano-stitch").start();
    }

    private int outputWidth() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            int mc = am == null ? 192 : am.getLargeMemoryClass();
            return mc >= 384 ? 6144 : 4096;
        } catch (Throwable t) { return 4096; }
    }

    private void progress(final float f, final String m) {
        ui.post(new Runnable() { @Override public void run() { if (progressText != null) progressText.setText(m + "  " + Math.round(f * 100) + "%"); } });
    }

    private void runStitch(List<ShotData> list, double fov, boolean fovOk, int outW) {
        String err = null; PanoStore.Meta meta = null;
        try {
            List<PanoStitcher.Shot> in = new ArrayList<PanoStitcher.Shot>();
            for (int i = 0; i < list.size(); i++) {
                ShotData sd = list.get(i);
                Bitmap bm = BitmapFactory.decodeByteArray(sd.jpg, 0, sd.jpg.length);
                if (bm == null) throw new RuntimeException("第 " + (i + 1) + " 张照片读取失败");
                int[] px = new int[bm.getWidth() * bm.getHeight()];
                bm.getPixels(px, 0, bm.getWidth(), 0, 0, bm.getWidth(), bm.getHeight());
                in.add(new PanoStitcher.Shot(bm.getWidth(), bm.getHeight(), px, PanoStitcher.rotateYaw(sd.R, -lon0)));
                bm.recycle();
            }
            PanoStitcher.Result res = PanoStitcher.stitch(in, fov, outW, new PanoStitcher.Progress() {
                @Override public boolean update(float f, String m) { progress(f * 0.9f, m); return !cancelStitch; }
            });
            progress(0.93f, "压缩 JPEG…");
            Bitmap out = Bitmap.createBitmap(res.w, res.h, Bitmap.Config.ARGB_8888);
            out.setPixels(res.argb, 0, res.w, 0, 0, res.w, res.h);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, 92, bo);
            out.recycle();
            byte[] pano = bo.toByteArray();
            PanoStore.Parsed p = new PanoStore.Parsed();
            p.name = PanoStore.defName(); p.source = "camera"; p.ext = "jpg"; p.w = res.w; p.h = res.h;
            p.pano = pano; p.thumb = PanoStore.makeThumb(pano); p.created = System.currentTimeMillis(); p.coverage = res.coverage;
            if (!fovOk) p.warns.add("没有读到这台手机的相机参数，拼接用的是默认视角 67°，接缝处可能有错位。");
            // 保存拼接信息和原始照片（长边 1280），以后能重新拼接 / 排查问题
            JSONObject mf = new JSONObject();
            JSONObject st = new JSONObject();
            st.put("method", "gyro"); st.put("platform", "android"); st.put("fovLong", Math.round(fov * 100) / 100.0); st.put("fovKnown", fovOk);
            st.put("outW", res.w); st.put("steps", STEPS);
            JSONArray gains = new JSONArray();
            for (float g : res.gains) gains.put(Math.round(g * 1000) / 1000.0);
            st.put("gains", gains);
            mf.put("stitch", st);
            JSONArray orig = new JSONArray();
            for (int i = 0; i < list.size(); i++) {
                ShotData sd = list.get(i);
                String fn = String.format(java.util.Locale.US, "originals/%03d.jpg", i + 1);
                JSONObject o = new JSONObject();
                o.put("file", fn); o.put("width", sd.w); o.put("height", sd.h); o.put("fov", Math.round(fov * 100) / 100.0);
                JSONArray rr = new JSONArray();
                float[] R2 = PanoStitcher.rotateYaw(sd.R, -lon0);
                for (float x : R2) rr.put(Math.round(x * 1e6) / 1e6);
                o.put("R", rr);
                orig.put(o);
                p.extras.put(fn, sd.jpg);
            }
            mf.put("originals", orig);
            p.manifest = mf;
            progress(0.97f, "保存…");
            meta = new PanoStore(this).add(p);
        } catch (PanoStitcher.Cancelled c) {
            err = "CANCEL";
        } catch (Throwable t) {
            err = t instanceof OutOfMemoryError ? "内存不足，拼接失败。可以少拍几张再试。" : (t.getMessage() == null ? t.toString() : t.getMessage());
        }
        final String ee = err; final PanoStore.Meta mm = meta;
        final boolean fovOk2 = fovOk;
        ui.post(new Runnable() { @Override public void run() {
            stitching = false; finishing = false;
            if (progressDlg != null) { try { progressDlg.dismiss(); } catch (Throwable ignore) { } progressDlg = null; }
            if (mm != null) {
                Intent it = new Intent().putExtra(EXTRA_ID, mm.id);
                if (!fovOk2) it.putExtra("warn", "没有读到这台手机的相机参数，拼接用的是默认视角 67°，接缝处可能有错位。");
                setResult(RESULT_OK, it); finish(); return;
            }
            refreshUi();
            if (!"CANCEL".equals(ee)) new AlertDialog.Builder(PanoCaptureActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("拼接失败").setMessage(ee).setPositiveButton("好", null).show();
        } });
    }

    // ───────────────────────── 取景叠加层 ─────────────────────────

    private final class Overlay extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private int progTarget = -1;
        private float prog;

        Overlay(Context c) { super(c); setClickable(false); }

        void setProgress(int t, float f) { progTarget = t; prog = f; }

        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight();
            // 中心十字
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f)); p.setColor(0xCCFFFFFF);
            c.drawLine(W / 2 - dp(14), H / 2, W / 2 + dp(14), H / 2, p);
            c.drawLine(W / 2, H / 2 - dp(14), W / 2, H / 2 + dp(14), p);
            if (!started || !haveR) return;
            double tanL = Math.tan(Math.toRadians(fovLong) / 2);
            double tx = tanL * 0.75, ty = tanL;                     // 竖直画面：短边 / 长边 = 3/4（照片是 4:3）
            if (jpegSize != null) { double a = jpegSize.getHeight() / (double) jpegSize.getWidth(); tx = tanL * a; }
            float[] R = curR;
            for (int k = 0; k < STEPS; k++) {
                double lam = lon0 + k * 2 * Math.PI / STEPS;
                double dx = Math.sin(lam), dz = -Math.cos(lam);
                double cz = R[2] * dx + R[8] * dz;                  // dy = 0
                if (cz >= -0.05) continue;
                double u = (R[0] * dx + R[6] * dz) / (-cz) / tx, v = (R[1] * dx + R[7] * dz) / (-cz) / ty;
                if (Math.abs(u) > 1.2 || Math.abs(v) > 1.2) continue;
                float X = (float) ((u + 1) / 2 * W), Y = (float) ((1 - v) / 2 * H);
                float r = dp(16);
                if (captured[k]) {
                    p.setStyle(Paint.Style.FILL); p.setColor(0xCC30D158);
                    c.drawCircle(X, Y, r, p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.5f)); p.setColor(Color.WHITE);
                    c.drawLine(X - r * .45f, Y, X - r * .1f, Y + r * .4f, p); c.drawLine(X - r * .1f, Y + r * .4f, X + r * .5f, Y - r * .4f, p);
                } else {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3)); p.setColor(k == progTarget ? DualUi.YELLOW : 0xE6FFFFFF);
                    c.drawCircle(X, Y, r, p);
                    if (k == progTarget && prog > 0) {
                        p.setColor(DualUi.YELLOW); p.setStrokeWidth(dp(5));
                        rf.set(X - r - dp(6), Y - r - dp(6), X + r + dp(6), Y + r + dp(6));
                        c.drawArc(rf, -90f, 360f * prog, false, p);
                    }
                }
            }
        }
    }
}
