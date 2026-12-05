package com.lucida.camera;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/**
 * 胶囊分段选择（设置页用），对应苹果的 GlassSegmented：
 *   长胶囊底 + 一块会滑动的胶囊滑块（选中项在滑块上，文字白色加粗；其它项半透明白字）；
 *   点哪一项，滑块弹簧一样滑过去；玻璃界面开着时滑块带高光描边。
 * 白色面板样式下底和滑块自动换成深色系，保证看得清。
 * 相机界面里的那些分段选择仍用 DualUi.seg（方形、黄色选中），不受影响。
 */
final class DualSegmented extends View {
    interface Cb { void on(int i); }

    private final String[] labels;
    private int sel;
    private float pos;                      // 滑块位置（以「第几项」为单位，动画中是小数）
    private final Cb cb;
    private ValueAnimator anim;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    DualSegmented(Context c, String[] labels, int sel, Cb cb) {
        super(c);
        this.labels = labels; this.sel = clamp(sel); this.pos = this.sel; this.cb = cb;
        setClickable(true);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(13f * getResources().getDisplayMetrics().scaledDensity);
        tp.setTypeface(android.os.Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.DEFAULT, 600, false) : Typeface.DEFAULT_BOLD);
    }

    private int clamp(int i) { return Math.max(0, Math.min(labels.length - 1, i)); }
    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    int selected() { return sel; }

    /** 外部同步选中项（不触发回调）。animate 为 true 时滑块滑过去 */
    void select(int i, boolean animate) {
        sel = clamp(i);
        if (anim != null) anim.cancel();
        if (!animate) { pos = sel; invalidate(); return; }
        anim = ValueAnimator.ofFloat(pos, sel);
        anim.setDuration(280); anim.setInterpolator(new OvershootInterpolator(1.1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) { pos = (Float) va.getAnimatedValue(); invalidate(); }
        });
        anim.start();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize((int) dp(120), w), resolveSize((int) dp(38), h));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return true;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) { getParent().requestDisallowInterceptTouchEvent(true); return true; }
        if (a == MotionEvent.ACTION_UP) {
            float w = (getWidth() - dp(6)) / labels.length;
            int i = clamp((int) ((e.getX() - dp(3)) / Math.max(1f, w)));
            if (i != sel) { select(i, true); if (cb != null) cb.on(i); }
            performClick();
            return true;
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        Context ctx = getContext();
        boolean light = PanelTheme.isLight(ctx);
        boolean glass = DualUi.glass && PanelTheme.isGlass(ctx);
        float W = getWidth(), H = getHeight(), pad = dp(3);
        // 底
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(light ? 0x14000000 : 0x1AFFFFFF);
        r.set(0, 0, W, H); c.drawRoundRect(r, H / 2, H / 2, p);
        if (glass) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, dp(0.8f))); p.setColor(0x33FFFFFF); r.inset(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2); c.drawRoundRect(r, H / 2, H / 2, p); p.setStyle(Paint.Style.FILL); }
        // 滑块
        float w = (W - pad * 2) / labels.length;
        float x = pad + w * pos;
        r.set(x, pad, x + w, H - pad);
        float tr = (H - pad * 2) / 2;
        if (glass) {
            p.setColor(0x47FFFFFF); c.drawRoundRect(r, tr, tr, p);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0x66FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, tr, tr, p); p.setShader(null);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, dp(1f))); p.setColor(0xB3FFFFFF);
            c.drawRoundRect(r.left + dp(.5f), r.top + dp(.5f), r.right - dp(.5f), r.bottom - dp(.5f), tr, tr, p);
            p.setStyle(Paint.Style.FILL);
        } else if (light) {
            p.setColor(0x26000000); c.drawRoundRect(r.left, r.top + dp(1f), r.right, r.bottom + dp(1f), tr, tr, p);    // 细阴影
            p.setColor(0xFFFFFFFF); c.drawRoundRect(r, tr, tr, p);
        } else {
            p.setColor(0x42FFFFFF); c.drawRoundRect(r, tr, tr, p);
        }
        // 文字：离滑块越近越白（滑动过程中平滑过渡）
        Paint.FontMetrics fm = tp.getFontMetrics();
        float ty = H / 2 - (fm.ascent + fm.descent) / 2;
        for (int i = 0; i < labels.length; i++) {
            float near = Math.max(0f, 1f - Math.abs(pos - i));            // 1 = 在滑块正中，0 = 离开
            tp.setColor(textColor(light, near));
            c.drawText(labels[i], pad + w * i + w / 2, ty, tp);
        }
    }

    /** 选中（near=1）→ 满不透明的主文字色；未选中（near=0）→ 70% */
    private static int textColor(boolean light, float near) {
        int base = light ? 0x141414 : 0xFFFFFF;
        int a = Math.round(255 * (0.7f + 0.3f * near));
        return (a << 24) | base;
    }
}
