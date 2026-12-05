package com.lucida.camera;

import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.view.Choreographer;
import android.view.View;

/**
 * 页面自己带折射（RenderEffect，Android 13+）。
 * 一个圆逐帧扩大或收缩：圆内显示页面，圆外隐藏（或反过来，invert）；圆的边缘把页面内容往圆心方向拉，
 * 并加一圈淡白的玻璃高光，所以边缘能看见折射。
 */
final class RevealAnimator {
    static final String TAG = "LucidaReveal";

    static final String AGSL =
        "uniform shader content;\n" +
        "uniform float2 uCenter;\n" +
        "uniform float uRadius;\n" +
        "uniform float uEdge;\n" +
        "uniform float uStrength;\n" +
        "uniform float uInvert;\n" +
        "half4 main(float2 p) {\n" +
        "    float2 d = p - uCenter;\n" +
        "    float dist = length(d);\n" +
        "    float front = dist - uRadius;\n" +
        "    float inside = 1.0 - smoothstep(-uEdge, uEdge, front);\n" +
        "    float show = mix(inside, 1.0 - inside, uInvert);\n" +
        "    float ring = exp(-front * front / (uEdge * uEdge * 0.5));\n" +
        "    float2 dir = d / max(dist, 1.0);\n" +
        "    float2 q = p - dir * ring * uStrength;\n" +
        "    half4 c = content.eval(q);\n" +
        "    float rim = ring * 0.45;\n" +
        "    c.rgb = min(c.rgb + half3(half(rim) * c.a), half3(c.a));\n" +
        "    return c * half(show);\n" +
        "}\n";

    /** 造着色器。invert=false：圆内显示（前进，页面从光源长出来）；invert=true：圆内隐藏（开屏退开）。失败返回 null */
    static RuntimeShader newShader(boolean invert) {
        try {
            RuntimeShader sh = new RuntimeShader(AGSL);
            sh.setFloatUniform("uEdge", 40f);
            sh.setFloatUniform("uStrength", 36f);
            sh.setFloatUniform("uInvert", invert ? 1f : 0f);
            return sh;
        } catch (Throwable t) {
            android.util.Log.e(TAG, "AGSL 折射着色器创建失败，退回普通波浪", t);
            return null;
        }
    }

    private View view;
    private RuntimeShader shader;
    private RenderEffect fx;
    private float cx, cy, cur, fromR, toR, maxR;
    private boolean running;
    private long startNs, durNs;
    private Runnable done;

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long nowNs) {
            if (!running || view == null) return;
            if (startNs < 0) startNs = nowNs;
            float t = Math.min(1f, (nowNs - startNs) / (float) durNs);
            float e = 1f - (1f - t) * (1f - t) * (1f - t);          // 接近 0.22,1,0.36,1 的缓动
            cur = fromR + (toR - fromR) * e;
            shader.setFloatUniform("uRadius", cur);
            view.setRenderEffect(fx);
            if (t >= 1f) {
                running = false;
                View v = view;
                v.setRenderEffect(null);
                v.setLayerType(View.LAYER_TYPE_NONE, null);
                Runnable d = done;
                done = null;
                if (d != null) d.run();
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        } };

    /** 让 v 的可见圆从半径 fromR 变到 toR（圆心 cx, cy）；结束时调用 onEnd。会先停掉正在进行的动画 */
    void run(View v, RuntimeShader sh, float cx, float cy, float fromR, float toR, long durMs, Runnable onEnd) {
        cancel();
        view = v; shader = sh; this.cx = cx; this.cy = cy;
        maxR = (float) Math.hypot(v.getWidth(), v.getHeight());
        fx = RenderEffect.createRuntimeShaderEffect(sh, "content");
        sh.setFloatUniform("uCenter", cx, cy);
        this.fromR = fromR; this.toR = toR; cur = fromR;
        sh.setFloatUniform("uRadius", fromR);
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);     // RenderEffect 只在硬件图层上生效
        v.setRenderEffect(fx);
        durNs = Math.max(1L, durMs) * 1000000L;
        startNs = -1L;
        done = onEnd;
        running = true;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    /** 停掉动画，不做收尾 */
    void cancel() {
        if (!running) return;
        running = false;
        done = null;
        Choreographer.getInstance().removeFrameCallback(frame);
    }

    boolean isRunning() { return running; }
    float radius() { return cur; }
    float maxR() { return maxR; }
    float cx() { return cx; }
    float cy() { return cy; }
    View view() { return view; }
    RuntimeShader shader() { return shader; }
}
