package com.lucida.camera;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

/**
 * 苹果样式的紧凑开关，尺寸和苹果的 GlassSwitch 一致：轨道 50×28dp，旋钮是 31×24dp 的长圆（不是正圆），距边 2dp。
 * 按住 / 点一下 / 拖动时旋钮变成「水滴」：毛玻璃 / 液态玻璃界面开着时是比旋钮大一圈（两侧各多 7dp、上下各多 5dp）的半透明玻璃水滴，
 * 带高光描边；玻璃关着时只是稍微拉长的白色旋钮。松手后变回纯白旋钮。可以按住旋钮左右拖，松手时按位置决定开 / 关。
 *
 * 水滴比轨道大，所以这个 View 自己比轨道大一圈（四周留出 BLEED_X / BLEED_Y），轨道画在正中。
 * 用 {@link #box} 把它包成一个 50×28dp 的布局块，放进行里的占位还是 50×28dp（不会撑高行）。
 */
final class DualSwitch extends View {
    interface Cb { void on(boolean v); }

    static final float TRACK_W = 50f, TRACK_H = 28f, KNOB_W = 31f, KNOB_H = 24f, INSET = 2f, BLEED_X = 7f, BLEED_Y = 5f;

    private boolean on;
    private float t;                       // 0 = 关，1 = 开（动画中间值）
    private float press;                   // 0 = 松开，1 = 按下（水滴）
    private Cb cb;
    private boolean dragging;
    private float downX, downT;
    private ValueAnimator posAnim, pressAnim;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    DualSwitch(Context c, boolean on, Cb cb) {
        super(c);
        this.on = on; this.t = on ? 1f : 0f; this.cb = cb;
        setClickable(true);
    }

    /** 把开关包进一个 50×28dp 的块里（开关本身比它大一圈，水滴才画得出来；外层不裁剪） */
    static FrameLayout box(Context c, DualSwitch sw) {
        float d = c.getResources().getDisplayMetrics().density;
        FrameLayout f = new FrameLayout(c) {
            @Override protected void onMeasure(int w, int h) {
                super.onMeasure(w, h);                                   // 先量里面的开关（比外框大一圈）
                float dd = getResources().getDisplayMetrics().density;
                setMeasuredDimension(Math.round(TRACK_W * dd), Math.round(TRACK_H * dd));   // 外框固定 50×28dp，不撑高行
            }
        };
        f.setClipChildren(false); f.setClipToPadding(false);
        f.addView(sw, new FrameLayout.LayoutParams(Math.round((TRACK_W + BLEED_X * 2) * d), Math.round((TRACK_H + BLEED_Y * 2) * d), Gravity.CENTER));
        return f;
    }

    boolean isOn() { return on; }

    void set(boolean v, boolean animate) {
        on = v;
        if (posAnim != null) posAnim.cancel();
        if (!animate) { t = v ? 1f : 0f; invalidate(); return; }
        posAnim = ValueAnimator.ofFloat(t, v ? 1f : 0f);
        posAnim.setDuration(380); posAnim.setInterpolator(new OvershootInterpolator(1.2f));
        posAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) { t = (Float) va.getAnimatedValue(); invalidate(); }
        });
        posAnim.start();
    }

    private void pressTo(float to) {
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(press, to);
        pressAnim.setDuration(to > press ? 200 : 280);
        pressAnim.setInterpolator(new OvershootInterpolator(to > press ? 1.6f : 0.9f));
        pressAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) { press = (Float) va.getAnimatedValue(); invalidate(); }
        });
        pressAnim.start();
    }

    private float usable() { return Math.max(1f, dp(TRACK_W - KNOB_W - INSET * 2)); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(dp(TRACK_W + BLEED_X * 2)), Math.round(dp(TRACK_H + BLEED_Y * 2)));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                if (posAnim != null) posAnim.cancel();
                downX = e.getX(); downT = t; dragging = false; pressTo(1f);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > dp(3)) dragging = true;
                if (dragging) { t = Math.max(0f, Math.min(1f, downT + dx / usable())); invalidate(); }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                boolean want = dragging ? t > .5f : !on;
                pressTo(0f);
                boolean changed = want != on;
                set(want, true);
                if (changed && cb != null) cb.on(on);
                performClick();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressTo(0f); set(on, true);
                return true;
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        boolean light = PanelTheme.isLight(getContext());
        float tt = Math.max(0f, Math.min(1f, t));
        float px = dp(BLEED_X), py = dp(BLEED_Y), tw = dp(TRACK_W), th = dp(TRACK_H);
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        // 轨道：关 = 淡色（深色面板用白 20%，白色面板用黑 16%），开 = 强调色，中间平滑过渡
        p.setColor(blend(light ? 0x29000000 : 0x33FFFFFF, DualUi.YELLOW, tt));
        r.set(px, py, px + tw, py + th); c.drawRoundRect(r, th / 2, th / 2, p);

        float kw = dp(KNOB_W), kh = dp(KNOB_H);
        float kl = px + dp(INSET) + usable() * tt;                  // 旋钮左边
        float kt = py + (th - kh) / 2f;                             // 旋钮上边
        boolean glass = DualUi.glass;
        if (glass && press > .02f) {
            // 纯白旋钮渐渐淡出
            int a = Math.round(255 * (1f - Math.min(1f, press)));
            if (a > 0) drawKnob(c, kl, kt, kw, kh, a);
            // 液态玻璃水滴：比旋钮大一圈，从 0.85 倍弹到 1 倍
            float s = 0.85f + 0.15f * Math.min(1.2f, press);
            float dw = (kw + dp(14)) * s, dh = (kh + dp(10)) * s;
            float cx = kl + kw / 2f, cy = kt + kh / 2f;
            r.set(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f);
            float pa = Math.min(1f, press);
            p.setColor(((int) (0x5C * pa) << 24) | 0xFFFFFF); c.drawRoundRect(r, dh / 2, dh / 2, p);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, ((int) (0x66 * pa) << 24) | 0xFFFFFF, ((int) (0x1A * pa) << 24) | 0xFFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, dh / 2, dh / 2, p);
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.2f)); p.setColor(((int) (0xCC * pa) << 24) | 0xFFFFFF);
            c.drawRoundRect(r.left + dp(.6f), r.top + dp(.6f), r.right - dp(.6f), r.bottom - dp(.6f), dh / 2, dh / 2, p);
            p.setStyle(Paint.Style.FILL);
        } else if (glass) {
            drawKnob(c, kl, kt, kw, kh, 255);
        } else {
            // 玻璃关着：按下时白色旋钮横向拉长约 14%
            float k = 1f + 0.14f * Math.max(0f, Math.min(1f, press));
            float cx = kl + kw / 2f, w2 = kw * k;
            drawKnob(c, cx - w2 / 2f, kt, w2, kh, 255);
        }
    }

    /** 纯白长圆旋钮（带一点下沿阴影） */
    private void drawKnob(Canvas c, float l, float tp, float w, float h, int alpha) {
        r.set(l, tp, l + w, tp + h);
        p.setColor(((0x33 * alpha / 255) << 24)); c.drawRoundRect(l - 0.5f, tp + dp(1), l + w + 0.5f, tp + h + dp(1.5f), h / 2, h / 2, p);
        p.setColor((alpha << 24) | 0xFFFFFF); c.drawRoundRect(r, h / 2, h / 2, p);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private static int blend(int a, int b, float t) {
        int aa = (int) (((a >>> 24) & 255) * (1 - t) + ((b >>> 24) & 255) * t);
        int rr = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int gg = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bb = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }
}
