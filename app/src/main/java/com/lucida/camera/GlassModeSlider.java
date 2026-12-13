package com.lucida.camera;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * 拍摄模式滑块（视频 / 照片），和苹果端、iPhone 相机同款：没有底板，只有一枚**液态玻璃胶囊**盖在选中的字上。
 * 胶囊盖住的那个字被放大一点（像透镜），选中的字用强调色；点一下切换，也可以左右拖动胶囊：拖动时胶囊跟着手指走、
 * 微微拉长（像一滴玻璃），松手吸附到最近的一项，快速甩动按方向走。玻璃样式关掉时是平面的浅色胶囊。
 */
final class GlassModeSlider extends View {
    interface OnChange { void onChange(int index); }

    private final String[] items;
    private final float itemW, h;
    private final float density;
    private final OnChange cb;
    private int sel;
    private float thumbX;                 // 胶囊左边（px）
    private float stretch;                // 0 … 1：拖动时拉长
    private boolean dragging;
    private float downX, downY, startThumbX;
    private VelocityTracker vt;
    private ValueAnimator moveAnim, stretchAnim;
    private final int slop;
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path thumbPath = new Path();
    private final RectF thumb = new RectF();

    GlassModeSlider(Context c, String[] items, int selected, OnChange cb) {
        super(c);
        this.items = items; this.cb = cb; this.sel = selected;
        density = c.getResources().getDisplayMetrics().density;
        itemW = 66 * density; h = 34 * density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        thumbX = selected * itemW;
        textP.setTypeface(Typeface.DEFAULT_BOLD); textP.setTextSize(15 * density); textP.setTextAlign(Paint.Align.CENTER);
        rimP.setStyle(Paint.Style.STROKE);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) { setMeasuredDimension(Math.round(itemW * items.length), Math.round(h)); }

    /** 程序切换（不触发 onChange）：模式被别处改了、录像中不让切要弹回去时用 */
    void select(int i, boolean animate) {
        sel = Math.max(0, Math.min(items.length - 1, i));
        if (dragging) return;
        animateThumbTo(sel * itemW, animate);
        invalidate();
    }

    private void animateThumbTo(float to, boolean animate) {
        if (moveAnim != null) moveAnim.cancel();
        if (!animate) { thumbX = to; invalidate(); return; }
        moveAnim = ValueAnimator.ofFloat(thumbX, to);
        moveAnim.setDuration(320);
        moveAnim.setInterpolator(new OvershootInterpolator(0.9f));
        moveAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { thumbX = (Float) a.getAnimatedValue(); invalidate(); }
        });
        moveAnim.start();
    }

    private void animateStretchTo(float to) {
        if (stretchAnim != null) stretchAnim.cancel();
        stretchAnim = ValueAnimator.ofFloat(stretch, to);
        stretchAnim.setDuration(180);
        stretchAnim.setInterpolator(new DecelerateInterpolator());
        stretchAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { stretch = (Float) a.getAnimatedValue(); invalidate(); }
        });
        stretchAnim.start();
    }

    private void commit(int i) {
        if (i == sel) return;
        sel = i;
        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        if (cb != null) cb.onChange(i);
    }

    private int nearest(float left) { return Math.max(0, Math.min(items.length - 1, Math.round(left / itemW))); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); startThumbX = thumbX; dragging = false;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain(); vt.addMovement(e);
                if (moveAnim != null) moveAnim.cancel();
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (vt != null) vt.addMovement(e);
                float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > slop) {
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    animateStretchTo(1f);
                }
                if (dragging) {
                    thumbX = Math.max(0, Math.min(itemW * (items.length - 1), startThumbX + dx));
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasDrag = dragging;
                dragging = false;
                int target;
                if (wasDrag && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    float vx = 0;
                    if (vt != null) { vt.addMovement(e); vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); }
                    target = nearest(thumbX + vx * 0.12f);                  // 甩动：按速度往前多算一点
                } else if (!wasDrag && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    target = Math.max(0, Math.min(items.length - 1, (int) (e.getX() / itemW)));
                } else target = sel;                                         // 取消：回到当前选中项
                if (vt != null) { vt.recycle(); vt = null; }
                animateStretchTo(0f);
                commit(target);
                animateThumbTo(sel * itemW, true);                           // commit 之后 sel 可能被调用方弹回，以 sel 为准
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override protected void onDraw(Canvas c) {
        float cx = thumbX + itemW / 2f, cy = h / 2f;
        float grow = stretch * 4 * density;
        thumb.set(thumbX - grow, -stretch * density, thumbX + itemW + grow, h + stretch * density);
        float r = thumb.height() / 2f;
        thumbPath.reset(); thumbPath.addRoundRect(thumb, r, r, Path.Direction.CW);
        int near = nearest(thumbX);
        float ty = cy - (textP.descent() + textP.ascent()) / 2f;

        // 1) 胶囊以外的字（正常大小）
        int sc = c.save();
        c.clipPath(thumbPath, Region.Op.DIFFERENCE);
        for (int i = 0; i < items.length; i++) {
            textP.setColor(i == near ? DualUi.YELLOW : 0xC7FFFFFF);
            c.drawText(items[i], itemW * i + itemW / 2f, ty, textP);
        }
        c.restoreToCount(sc);

        // 2) 胶囊：玻璃（或平面浅色）
        boolean glass = DualUi.glass;
        fillP.setStyle(Paint.Style.FILL);
        fillP.setShader(null);
        fillP.setColor(glass ? 0x2EFFFFFF : 0x29FFFFFF);
        c.drawPath(thumbPath, fillP);
        if (glass) {
            fillP.setShader(new LinearGradient(0, thumb.top, 0, thumb.bottom, 0x3DFFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP));   // 上亮下暗的玻璃光泽
            c.drawPath(thumbPath, fillP);
            fillP.setShader(null);
            float sw = Math.max(1f, 1.1f * density);
            rimP.setStrokeWidth(sw);
            rimP.setShader(new LinearGradient(thumb.left, thumb.top, thumb.right, thumb.bottom, 0xB3FFFFFF, 0x40FFFFFF, Shader.TileMode.CLAMP));
            RectF rr = new RectF(thumb.left + sw / 2, thumb.top + sw / 2, thumb.right - sw / 2, thumb.bottom - sw / 2);
            c.drawRoundRect(rr, Math.max(0f, r - sw / 2), Math.max(0f, r - sw / 2), rimP);
            rimP.setShader(null);
        }

        // 3) 胶囊里的字：放大一点（透镜）
        sc = c.save();
        c.clipPath(thumbPath);
        c.scale(1.12f, 1.12f, cx, cy);
        for (int i = 0; i < items.length; i++) {
            textP.setColor(i == near ? DualUi.YELLOW : 0xE6FFFFFF);
            c.drawText(items[i], itemW * i + itemW / 2f, ty, textP);
        }
        c.restoreToCount(sc);
    }
}
