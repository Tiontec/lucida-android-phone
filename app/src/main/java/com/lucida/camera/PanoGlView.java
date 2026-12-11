package com.lucida.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.view.MotionEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * 360° 球形全景查看器（3.5.0）。做法和网页版一致：画一个铺满屏幕的方块，片元着色器按每个像素的视线方向反算经纬度，
 * 再到 2:1 等距柱状图里取色——没有球体网格，所以不会有接缝和拉伸。
 *   投影约定（与网页版、.sphere 文件一致）：相机朝 -z，x 向右，y 向上；lon = atan2(x, -z)，lat = asin(y)；
 *   u = lon/2π + 0.5，v = 0.5 − lat/π（v = 0 在图片最上面）。
 *   视角矩阵 R = ryF(yaw) · rx(pitch)；细节层级 L 由「一个屏幕像素对应多少角度」算出，避免 lon 回绕处出现一条接缝线。
 * 手势：单指拖动环视（带惯性），双指捏合改视野（25°~110°，默认 75°），轻点一下通知外面（隐藏 / 显示按钮）。
 * 需要 OpenGL ES 3.0（安卓 4.3 以上的设备都有）；不支持时由调用方（PanoActivity）提前拦住。
 */
final class PanoGlView extends GLSurfaceView {
    interface Listener {
        /** 轻点画面（用来显示 / 隐藏按钮） */
        void onTap();
        /** 图片贴图失败 / 着色器编译失败：msg 给用户看 */
        void onError(String msg);
        /** 画面上下文被系统回收后需要重新给图（调用方重新解码当前全景） */
        void onNeedTexture();
    }

    /** 视野范围（度）：放大到 5°、缩小到 170°，默认 75°（3.8.1：原来是 25°~110°）。再小只会更糊；接近 180° 时投影会失效，所以不放更大 */
    static final float FOV_DEFAULT = 75f, FOV_MIN = 5f, FOV_MAX = 170f;
    private static final double D2R = Math.PI / 180.0;

    private final Renderer renderer = new Renderer();
    private Listener listener;

    // 视角（界面线程写，GL 线程读）
    private volatile float yaw, pitch, fov = FOV_DEFAULT;
    private float vy, vp;                                  // 惯性速度（弧度 / 秒）
    private long lastFrameNs;
    private boolean flinging;

    // 触摸
    private float lastX, lastY, pinchDist, moved;
    private long downT;
    private final float tapSlop;

    PanoGlView(Context c) {
        super(c);
        setEGLContextClientVersion(3);
        setPreserveEGLContextOnPause(true);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        tapSlop = 8f * c.getResources().getDisplayMetrics().density;
    }

    void setListener(Listener l) { listener = l; }

    /** 手机是否支持 OpenGL ES 3.0 */
    static boolean supported(Context c) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
        } catch (Throwable t) { return false; }
    }

    private final Object pendingLock = new Object();
    private Bitmap pending;

    /** 换一张全景图（任意线程调用）。图先挂起，等绘制线程里（确定有 GL 上下文时）再上传，上传完会回收这张 Bitmap */
    void setPanorama(Bitmap bm) {
        synchronized (pendingLock) {
            if (pending != null && pending != bm && !pending.isRecycled()) pending.recycle();
            pending = bm;
        }
        requestRender();
    }

    boolean hasTexture() { synchronized (pendingLock) { return renderer.tex != 0 || pending != null; } }

    void resetView() {
        yaw = 0f; pitch = 0f; fov = FOV_DEFAULT; vy = 0f; vp = 0f;
        requestRender();
    }

    // ───────────────────────── 手势 ─────────────────────────

    @Override public boolean onTouchEvent(MotionEvent e) {
        int n = e.getPointerCount();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                lastX = e.getX(); lastY = e.getY(); moved = 0f; downT = e.getEventTime(); vy = 0f; vp = 0f; flinging = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (n == 2) { pinchDist = dist(e); moved += 999f; }
                vy = 0f; vp = 0f;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (n >= 2) {
                    float d = dist(e);
                    if (pinchDist > 0f && d > 1f) setFov(fov * pinchDist / d);       // 手指张开 → 视野变小（放大）
                    pinchDist = d; moved += 999f;
                    requestRender();
                } else {
                    float x = e.getX(), y = e.getY(), dx = x - lastX, dy = y - lastY;
                    lastX = x; lastY = y; moved += Math.abs(dx) + Math.abs(dy);
                    drag(dx, dy);
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP: {
                if (n == 2) {                                  // 两指变一指：从剩下那根的位置继续拖，避免画面跳一下
                    int keep = e.getActionIndex() == 0 ? 1 : 0;
                    lastX = e.getX(keep); lastY = e.getY(keep); pinchDist = 0f;
                }
                return true; }
            case MotionEvent.ACTION_UP:
                if (moved < tapSlop && e.getEventTime() - downT < 400) { if (listener != null) listener.onTap(); }
                else startFling();
                pinchDist = 0f;
                return true;
            case MotionEvent.ACTION_CANCEL:
                pinchDist = 0f; startFling();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private static float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void setFov(float f) { fov = Math.max(FOV_MIN, Math.min(FOV_MAX, f)); }

    private void clampPitch() {
        float lim = (float) (Math.PI / 2 - 1e-3);
        pitch = Math.max(-lim, Math.min(lim, pitch));
    }

    /** 拖动：手指往右拖 → 画面跟着往右走（视线往左转）。画面中心附近「手指粘住内容」：1 像素 = 2·tan(视野/2)/屏高 弧度；
     *  视野超过 120° 后不再加快（否则宽视野下转得太猛）。原来是「一屏高度 = 视野」，视野小时一样，视野大了会明显偏慢 */
    private void drag(float dx, float dy) {
        float h = Math.max(1f, getHeight());
        float k = (float) (2.0 * Math.tan(Math.toRadians(Math.min(fov, 120f)) / 2.0) / h);
        yaw -= dx * k; pitch += dy * k; clampPitch();
        vy = -dx * k * 60f; vp = dy * k * 60f;
        requestRender();
    }

    private void startFling() {
        if (Math.abs(vy) < 1e-3f && Math.abs(vp) < 1e-3f) return;
        if (flinging) return;
        flinging = true; lastFrameNs = System.nanoTime();
        postOnAnimation(flingStep);
    }

    private final Runnable flingStep = new Runnable() {
        @Override public void run() {
            if (!flinging) return;
            long now = System.nanoTime();
            float dt = Math.min(0.05f, (now - lastFrameNs) / 1e9f);
            lastFrameNs = now;
            if (Math.abs(vy) > 1e-3f || Math.abs(vp) > 1e-3f) {
                yaw += vy * dt; pitch += vp * dt; clampPitch();
                float f = (float) Math.pow(0.04, dt);              // 每秒衰减到 4%
                vy *= f; vp *= f;
                requestRender();
                postOnAnimation(this);
            } else flinging = false;
        }
    };

    // ───────────────────────── 渲染 ─────────────────────────

    private final class Renderer implements GLSurfaceView.Renderer {
        private static final String VS = "#version 300 es\n"
                + "in vec2 a; out vec2 p;\n"
                + "void main(){ p = a; gl_Position = vec4(a, 0.0, 1.0); }\n";
        private static final String FS = "#version 300 es\n"
                + "precision highp float;\n"
                + "in vec2 p; out vec4 o;\n"
                + "uniform sampler2D t; uniform mat3 M; uniform vec2 S; uniform vec2 P; uniform float W;\n"
                + "void main(){\n"
                + "  float a = p.x * S.x, b = p.y * S.y;\n"
                + "  vec3 d = normalize(vec3(a, b, -1.0));\n"
                + "  vec3 w = M * d;\n"
                + "  float lon = atan(w.x, -w.z);\n"
                + "  float lat = asin(clamp(w.y, -1.0, 1.0));\n"
                + "  vec2 uv = vec2(lon * 0.15915494 + 0.5, 0.5 - lat * 0.31830989);\n"
                // 细节层级按「这个像素在球面上对应多大的角度」逐像素算（宽视野下边缘的像素比中心的小得多，用中心值会把边缘糊掉）：
                // 切平面上 a、b 方向各走一个像素对应的角度 = sqrt(1+b²)/(1+a²+b²)·S.x·P.x 和 sqrt(1+a²)/(1+a²+b²)·S.y·P.y
                + "  float n2 = 1.0 + a * a + b * b;\n"
                + "  float gx = sqrt(1.0 + b * b) / n2 * S.x * P.x;\n"
                + "  float gy = sqrt(1.0 + a * a) / n2 * S.y * P.y;\n"
                + "  float L = max(0.0, log2(max(1e-6, W * max(gx, gy) * 0.15915494)));\n"
                + "  o = vec4(textureLod(t, uv, L).rgb, 1.0);\n"
                + "}\n";

        private int prog, locA, locM, locS, locP, locW, locT;
        volatile int tex;
        private int texW = 1;
        private int vpW = 1, vpH = 1;
        private FloatBuffer quad;
        private final float[] m = new float[9];

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
            tex = 0;                                           // 新的上下文：旧贴图已经没了
            try {
                int vs = compile(GLES30.GL_VERTEX_SHADER, VS), fs = compile(GLES30.GL_FRAGMENT_SHADER, FS);
                prog = GLES30.glCreateProgram();
                GLES30.glAttachShader(prog, vs); GLES30.glAttachShader(prog, fs);
                GLES30.glLinkProgram(prog);
                int[] ok = new int[1];
                GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0);
                if (ok[0] == 0) throw new RuntimeException(GLES30.glGetProgramInfoLog(prog));
                locA = GLES30.glGetAttribLocation(prog, "a");
                locM = GLES30.glGetUniformLocation(prog, "M"); locS = GLES30.glGetUniformLocation(prog, "S");
                locP = GLES30.glGetUniformLocation(prog, "P"); locW = GLES30.glGetUniformLocation(prog, "W"); locT = GLES30.glGetUniformLocation(prog, "t");
            } catch (RuntimeException e) {
                fail("显示全景用的着色器编译失败：" + e.getMessage());
                prog = 0; return;
            }
            float[] v = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
            quad = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(v).position(0);
            GLES30.glClearColor(0f, 0f, 0f, 1f);
            post(new Runnable() { @Override public void run() { if (listener != null) listener.onNeedTexture(); } });
        }

        @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
            vpW = Math.max(1, w); vpH = Math.max(1, h);
            GLES30.glViewport(0, 0, vpW, vpH);
        }

        @Override public void onDrawFrame(GL10 gl) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            Bitmap np;
            synchronized (pendingLock) { np = pending; pending = null; }
            if (np != null && prog != 0) upload(np);              // 在有 GL 上下文的绘制线程里上传
            if (prog == 0 || tex == 0 || quad == null) return;
            float yw = yaw, pt = pitch, fv = fov;
            // R = ryF(yaw) · rx(pitch)（按行存放），传给着色器时转成按列
            float cy = (float) Math.cos(yw), sy = (float) Math.sin(yw), cp = (float) Math.cos(pt), sp = (float) Math.sin(pt);
            float[] a = {cy, 0f, -sy, 0f, 1f, 0f, sy, 0f, cy};         // ryF(yaw) = ry(-yaw)
            float[] b = {1f, 0f, 0f, 0f, cp, -sp, 0f, sp, cp};         // rx(pitch)
            float[] r = new float[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
            m[0] = r[0]; m[1] = r[3]; m[2] = r[6]; m[3] = r[1]; m[4] = r[4]; m[5] = r[7]; m[6] = r[2]; m[7] = r[5]; m[8] = r[8];
            float ty = (float) Math.tan(fv * D2R / 2.0), tx = ty * vpW / (float) vpH;
            GLES30.glUseProgram(prog);
            GLES30.glUniformMatrix3fv(locM, 1, false, m, 0);
            GLES30.glUniform2f(locS, tx, ty);
            GLES30.glUniform2f(locP, 2f / vpW, 2f / vpH);                // 一个屏幕像素在 −1..1 的画面坐标里有多大
            GLES30.glUniform1f(locW, (float) texW);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
            GLES30.glUniform1i(locT, 0);
            GLES30.glEnableVertexAttribArray(locA);
            GLES30.glVertexAttribPointer(locA, 2, GLES30.GL_FLOAT, false, 0, quad);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glDisableVertexAttribArray(locA);
        }

        /** 在 GL 线程上传贴图：太大就先缩小到 GPU 允许的尺寸；上传完回收 Bitmap */
        void upload(Bitmap bm) {
            if (bm == null || bm.isRecycled()) return;
            try {
                int[] mt = new int[1];
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, mt, 0);
                int cap = Math.max(1024, mt[0]);
                Bitmap use = bm;
                if (bm.getWidth() > cap || bm.getHeight() > cap) {
                    float k = Math.min(cap / (float) bm.getWidth(), cap / (float) bm.getHeight());
                    use = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(bm.getWidth() * k)), Math.max(1, Math.round(bm.getHeight() * k)), true);
                }
                int[] t = new int[1];
                GLES30.glGenTextures(1, t, 0);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT);          // 经度方向回绕
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, use, 0);
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
                int err = GLES30.glGetError();
                if (err != GLES30.GL_NO_ERROR) {
                    GLES30.glDeleteTextures(1, t, 0);
                    if (use != bm) use.recycle();
                    fail("GPU 贴图失败（图片可能太大），错误码 " + err);
                    return;
                }
                int old = tex;
                texW = use.getWidth();
                tex = t[0];
                if (old != 0) GLES30.glDeleteTextures(1, new int[]{old}, 0);
                if (use != bm) use.recycle();
                bm.recycle();
            } catch (OutOfMemoryError oom) {
                fail("内存不足，无法显示这张全景");
                return;
            }
            requestRender();
        }

        private int compile(int type, String src) {
            int s = GLES30.glCreateShader(type);
            GLES30.glShaderSource(s, src);
            GLES30.glCompileShader(s);
            int[] ok = new int[1];
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) { String log = GLES30.glGetShaderInfoLog(s); GLES30.glDeleteShader(s); throw new RuntimeException(log); }
            return s;
        }

        private void fail(final String msg) {
            post(new Runnable() { @Override public void run() { if (listener != null) listener.onError(msg); } });
        }
    }
}
