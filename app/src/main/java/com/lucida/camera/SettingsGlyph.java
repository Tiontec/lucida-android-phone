package com.lucida.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 设置页里的两个小符号，用画的（不依赖字体，所有手机上粗细和位置都一样）：
 *   CHEVRON = 右箭头（对应苹果的 chevron.right），颜色跟着面板样式（PanelTheme.chevron）；
 *   CHECK   = 对勾（对应苹果的 checkmark），颜色是强调色（DualUi.YELLOW，换皮肤会跟着变）。
 * 它们是普通的 View：可以 setVisibility、setRotation（版本页的「展开 / 收起」箭头会转 90°）。
 */
final class SettingsGlyph extends View {
    static final int CHEVRON = 0, CHECK = 1;

    private final int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    SettingsGlyph(Context c, int kind) {
        super(c);
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        setClickable(false);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onMeasure(int w, int h) {
        // 箭头 9×14dp，对勾 18×14dp（比符号本身略大一圈，留出描边的空间）
        int mw = Math.round(dp(kind == CHEVRON ? 9f : 18f)), mh = Math.round(dp(14f));
        setMeasuredDimension(resolveSize(mw, w), resolveSize(mh, h));
    }

    @Override protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight(), cx = W / 2f, cy = H / 2f;
        path.reset();
        if (kind == CHEVRON) {
            p.setColor(PanelTheme.chevron(getContext()));
            p.setStrokeWidth(dp(2f));
            float hh = dp(5.6f), hw = dp(3.1f);                      // 半高 5.6dp、半宽 3.1dp：和 SF Symbols 的 chevron.right 比例接近
            path.moveTo(cx - hw, cy - hh); path.lineTo(cx + hw, cy); path.lineTo(cx - hw, cy + hh);
        } else {
            p.setColor(DualUi.YELLOW);
            p.setStrokeWidth(dp(2.4f));
            float s = dp(1f);
            path.moveTo(cx - 6.2f * s, cy + 0.2f * s); path.lineTo(cx - 2.2f * s, cy + 4.4f * s); path.lineTo(cx + 6.4f * s, cy - 4.8f * s);
        }
        c.drawPath(path, p);
    }
}
