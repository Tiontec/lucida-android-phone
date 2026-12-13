package com.lucida.camera;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/**
 * 多功能面板的液态玻璃背景（和苹果的面板一样）：
 *   ① 背后的取景画面实时模糊（取景小图缩小再做两遍方框模糊），颜色饱和度略提高；
 *   ② 液态玻璃样式下，面板边缘一圈（约 22dp）把背后的画面向边缘「压缩弯折」，像玻璃厚边的折射；毛玻璃样式只有模糊；
 *   ③ 压暗一层 + 一层淡淡的白，再画一圈左上亮、右下次亮的细边。
 * 取景画面还没出来 / 取不到时，退回原来的半透明深色。圆角跟着 shape（缩放展开动画会改它的圆角）。
 */
final class GlassPanelDrawable extends Drawable {
    private static final int BASE = 0xFF0B0B0D;           // 取景区以外（底栏等）的底色
    private static final int DIV = 6;                     // 模糊用的小图 = 面板尺寸 / DIV（本身就是一次很强的模糊）
    private static final int BLUR_R = 3;                  // 小图上再做的方框模糊半径
    private static final int MESH_W = 64, MESH_H = 96;    // 边缘折射网格
    private static final float BAND_DP = 22f;             // 边缘折射带宽

    private final View host;
    private final GradientDrawable shape;
    private final float density;
    private final boolean refract;
    private Bitmap blur;
    private int blurGen = -1, bw, bh;
    private final Paint meshP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG), rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rf = new RectF();
    private float[] verts;
    private boolean loggedOk;
    private int vertsW = -1, vertsH = -1;
    private Shader rimShader;
    private int rimW = -1, rimH = -1;
    private final int[] pl = new int[2];

    GlassPanelDrawable(View host, GradientDrawable shape, float density, boolean refract) {
        this.host = host; this.shape = shape; this.density = density; this.refract = refract;
        ColorMatrix cm = new ColorMatrix(); cm.setSaturation(1.25f);
        meshP.setColorFilter(new ColorMatrixColorFilter(cm));
        rimP.setStyle(Paint.Style.STROKE);
    }

    private float radius(float w, float h) { return Math.min(shape.getCornerRadius(), Math.min(w, h) / 2f); }

    private boolean failedLogged, firstDraw = true;

    @Override public void draw(Canvas c) {
        try {
            if (firstDraw) { firstDraw = false; CrashProbe.mark("多功能面板：玻璃背景开始画第一帧"); }
            drawImpl(c);
        } catch (Throwable t) {
            // 绘制出错：画一层普通的半透明深色，不让面板因为背景出问题而崩溃；只记一次
            if (!failedLogged) { failedLogged = true; AppLog.caught("多功能面板", "玻璃背景绘制失败，改用普通深色", t); }
            Rect b = getBounds();
            fillP.setStyle(Paint.Style.FILL); fillP.setColor(0xB8121214);
            rf.set(b.left, b.top, b.right, b.bottom);
            float r = radius(b.width(), b.height());
            c.drawRoundRect(rf, r, r, fillP);
        }
    }

    private void drawImpl(Canvas c) {
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        if (w < 2 || h < 2) return;
        float r = radius(w, h);
        float band = refract ? BAND_DP * density : 0f, m = band * 0.6f;
        rf.set(b.left, b.top, b.right, b.bottom);
        clip.reset(); clip.addRoundRect(rf, r, r, Path.Direction.CW);
        int sc = c.save();
        c.clipPath(clip);
        c.translate(b.left, b.top);
        boolean ok = prepare(w, h, m);
        if (ok && !loggedOk) { loggedOk = true; AppLog.info("多功能面板", "玻璃背景：已取到背后的取景画面 " + bw + "x" + bh + "（模糊）" + (refract ? "，带边缘折射" : "")); }
        c.drawColor(BASE);
        if (ok && blur != null) {
            if (refract && band > 0) {
                if (verts == null || vertsW != Math.round(w) || vertsH != Math.round(h)) buildVerts(w, h, band, m);
                c.drawBitmapMesh(blur, MESH_W, MESH_H, verts, 0, null, 0, meshP);
            } else {
                rf.set(0, 0, w, h);
                c.drawBitmap(blur, null, rf, meshP);
            }
        } else {
            fillP.setStyle(Paint.Style.FILL); fillP.setColor(0xB8121214); c.drawRect(0, 0, w, h, fillP);   // 没有取景画面：和原来一样的半透明深色
        }
        fillP.setStyle(Paint.Style.FILL);
        fillP.setColor(0x40000000); c.drawRect(0, 0, w, h, fillP);     // 压暗
        fillP.setColor(0x1AFFFFFF); c.drawRect(0, 0, w, h, fillP);     // 一层淡淡的白
        c.restoreToCount(sc);
        // 细边
        float sw = Math.max(1f, 1.2f * density);
        if (rimShader == null || rimW != Math.round(w) || rimH != Math.round(h)) {
            rimShader = new LinearGradient(0, 0, w, h, 0xB3FFFFFF, 0x38FFFFFF, Shader.TileMode.CLAMP);
            rimW = Math.round(w); rimH = Math.round(h);
        }
        rimP.setStrokeWidth(sw); rimP.setShader(rimShader);
        c.save(); c.translate(b.left, b.top);
        rf.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        c.drawRoundRect(rf, Math.max(0f, r - sw / 2), Math.max(0f, r - sw / 2), rimP);
        c.restore();
    }

    /** 取景小图来了新的一帧（或尺寸变了）就重新做一次模糊底；返回是否有可用的模糊底。 */
    private boolean prepare(float w, float h, float m) {
        int gen = GlassRefract.I.panelTouch();
        int dw = Math.max(8, Math.round((w + 2 * m) / DIV)), dh = Math.max(8, Math.round((h + 2 * m) / DIV));
        if (blur != null && gen == blurGen && dw == bw && dh == bh) return true;
        View p = host.getParent() instanceof View ? (View) host.getParent() : null;
        if (p == null) return blur != null;
        p.getLocationOnScreen(pl);
        // 面板「不带缩放」时在屏幕上的位置（缩放展开动画期间也按最终位置取背后的画面，面板缩放时玻璃跟着变形，不会跳）
        float sx = pl[0] + host.getLeft() - m, sy = pl[1] + host.getTop() - m;
        if (blur == null || bw != dw || bh != dh) { blur = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888); bw = dw; bh = dh; }
        Canvas bc = new Canvas(blur);
        bc.drawColor(BASE);
        boolean ok = GlassRefract.I.drawBehind(bc, sx, sy, w + 2 * m, h + 2 * m, dw, dh);
        if (!ok) { blur = null; blurGen = -1; return false; }
        boxBlur(blur, BLUR_R);
        blurGen = gen;
        return true;
    }

    /** 方框模糊（水平 + 垂直各一遍，做两轮，近似高斯）。 */
    private static void boxBlur(Bitmap bm, int r) {
        int w = bm.getWidth(), h = bm.getHeight();
        int[] a = new int[w * h], t = new int[w * h];
        bm.getPixels(a, 0, w, 0, 0, w, h);
        for (int it = 0; it < 2; it++) {
            blurPass(a, t, w, h, r, true);
            blurPass(t, a, w, h, r, false);
        }
        bm.setPixels(a, 0, w, 0, 0, w, h);
    }
    private static void blurPass(int[] src, int[] dst, int w, int h, int r, boolean horizontal) {
        int outer = horizontal ? h : w, inner = horizontal ? w : h;
        int div = 2 * r + 1;
        for (int o = 0; o < outer; o++) {
            long sa = 0, sr = 0, sg = 0, sb = 0;
            for (int k = -r; k <= r; k++) {
                int i = Math.max(0, Math.min(inner - 1, k));
                int px = src[horizontal ? o * w + i : i * w + o];
                sa += px >>> 24; sr += (px >> 16) & 255; sg += (px >> 8) & 255; sb += px & 255;
            }
            for (int i = 0; i < inner; i++) {
                dst[horizontal ? o * w + i : i * w + o] = ((int) (sa / div) << 24) | ((int) (sr / div) << 16) | ((int) (sg / div) << 8) | (int) (sb / div);
                int add = Math.min(inner - 1, i + r + 1), sub = Math.max(0, i - r);
                int pa = src[horizontal ? o * w + add : add * w + o], ps = src[horizontal ? o * w + sub : sub * w + o];
                sa += (pa >>> 24) - (ps >>> 24);
                sr += ((pa >> 16) & 255) - ((ps >> 16) & 255);
                sg += ((pa >> 8) & 255) - ((ps >> 8) & 255);
                sb += (pa & 255) - (ps & 255);
            }
        }
    }

    /**
     * 边缘折射网格：模糊小图覆盖「面板 + 四周各 m 的余量」，网格把边缘 band 宽的一圈压缩（余量被压进这一圈里），
     * 中间部分 1:1，压缩程度越靠边越强，并且和中间部分斜率连续（没有折痕）。
     */
    private void buildVerts(float w, float h, float band, float m) {
        verts = new float[(MESH_W + 1) * (MESH_H + 1) * 2];
        for (int j = 0; j <= MESH_H; j++) {
            float dy = bend(-m + (h + 2 * m) * j / MESH_H, h, band, m);
            for (int i = 0; i <= MESH_W; i++) {
                int k = (j * (MESH_W + 1) + i) * 2;
                verts[k] = bend(-m + (w + 2 * m) * i / MESH_W, w, band, m);
                verts[k + 1] = dy;
            }
        }
        vertsW = Math.round(w); vertsH = Math.round(h);
    }
    /** 源坐标 v（面板坐标，-m … len+m）→ 目标坐标 0 … len */
    private static float bend(float v, float len, float band, float m) {
        float p = (band + m) / band;
        if (v < band) return band * (float) Math.pow(Math.max(0f, (v + m) / (band + m)), p);
        if (v > len - band) return len - band * (float) Math.pow(Math.max(0f, (len + m - v) / (band + m)), p);
        return v;
    }

    @Override public void getOutline(Outline outline) {
        Rect b = getBounds();
        outline.setRoundRect(b, radius(b.width(), b.height()));
    }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
