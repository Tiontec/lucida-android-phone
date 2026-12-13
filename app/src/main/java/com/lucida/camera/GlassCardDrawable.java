package com.lucida.camera;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 设置页卡片在「玻璃」主题下的样子，数值是从苹果端设置页截图里量出来的（黑色页面上）：
 *  · 液态玻璃（苹果 iOS 26 的系统液态玻璃）：整张卡片是一块匀净的 #202020（约 12.5% 白），没有渐变；
 *    只在上边缘有一条很细的高光线（约 #515151），左右两边几乎看不出来。
 *  · 毛玻璃：约 11% 白的底 + 一圈左上亮、右下次亮、中间几乎透明的细描边（苹果的 GlassRim：0.85 / 0.10 / 0 / 0.38）。
 * 以前安卓是 28% 白的渐变加 45% 白的粗描边，整张卡片亮了一倍多，所以和苹果不一样。
 */
final class GlassCardDrawable extends Drawable {
    private final float r, density;
    private final boolean liquid;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private Shader shader;
    private int shW = -1, shH = -1;

    GlassCardDrawable(float radiusPx, boolean liquid, float density) {
        this.r = radiusPx; this.liquid = liquid; this.density = density;
        fill.setStyle(Paint.Style.FILL);
        rim.setStyle(Paint.Style.STROKE);
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        if (w < 2 || h < 2) return;
        float rr = Math.min(r, Math.min(w, h) / 2f);
        fill.setColor(liquid ? 0x20FFFFFF : 0x1CFFFFFF);
        rf.set(b.left, b.top, b.right, b.bottom);
        c.drawRoundRect(rf, rr, rr, fill);
        float sw = Math.max(1f, (liquid ? 1.0f : 1.2f) * density);
        if (shader == null || shW != Math.round(w) || shH != Math.round(h)) {
            if (liquid) {
                shader = new LinearGradient(0, b.top, 0, b.bottom,
                        new int[]{0x57FFFFFF, 0x12FFFFFF, 0x08FFFFFF, 0x0FFFFFFF}, new float[]{0f, 0.10f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            } else {
                shader = new LinearGradient(b.left, b.top, b.right, b.bottom,
                        new int[]{0xD9FFFFFF, 0x1AFFFFFF, 0x00FFFFFF, 0x61FFFFFF}, new float[]{0f, 0.32f, 0.62f, 1f}, Shader.TileMode.CLAMP);
            }
            shW = Math.round(w); shH = Math.round(h);
        }
        rim.setShader(shader);
        rim.setStrokeWidth(sw);
        rf.set(b.left + sw / 2, b.top + sw / 2, b.right - sw / 2, b.bottom - sw / 2);
        c.drawRoundRect(rf, Math.max(0f, rr - sw / 2), Math.max(0f, rr - sw / 2), rim);
    }

    @Override public void getOutline(Outline outline) {
        Rect b = getBounds();
        outline.setRoundRect(b, Math.min(r, Math.min(b.width(), b.height()) / 2f));
    }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
