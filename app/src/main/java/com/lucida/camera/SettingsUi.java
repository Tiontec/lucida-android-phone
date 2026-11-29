package com.lucida.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 设置页的小部件（2.7.2 重新设计）。和 iOS 的 SettingsRows.swift 对应。
 * 视觉规则：
 *  - 卡片：16 dp 圆角，淡淡的描边（玻璃模式走 DualUi.surface）；行与行之间用左侧缩进 16 dp 的细线。
 *  - 行：标题 16 sp，说明 13 sp（比标题暗），右侧的当前值用强调色（黄 / 蓝，随皮肤），箭头是画出来的细线箭头。
 *  - 分组标题：强调色粗体 + 右侧细线；卡片上方的小标题和卡片下方的说明都是灰色小字。
 *  - 所有颜色都从 PanelTheme / DualUi.YELLOW 取，不写死。
 */
final class SettingsUi {
    private SettingsUi() {}

    static int dp(Context c, float v) { return DualUi.dp(c, v); }

    // ───────── 文字 ─────────

    /** 分组标题：强调色粗体 + 右边一条细线 */
    static View heading(Context c, String title) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(c, 4), 0, 0, 0);
        TextView t = DualUi.label(c, title, 15, DualUi.YELLOW);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.04f);
        h.addView(t, new LinearLayout.LayoutParams(-2, -2));
        View line = new View(c);
        line.setBackgroundColor((DualUi.YELLOW & 0x00FFFFFF) | 0x40000000);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.max(1, dp(c, 1)), 1f);
        lp.leftMargin = dp(c, 12);
        h.addView(line, lp);
        return h;
    }

    /** 卡片上方的小标题（灰色） */
    static View subhead(Context c, String s) {
        TextView t = DualUi.label(c, s, 13, PanelTheme.value(c));
        t.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        return t;
    }

    /** 卡片下方的说明（更小、更暗） */
    static View note(Context c, String s) {
        TextView t = DualUi.label(c, s, 12, PanelTheme.note(c));
        t.setLineSpacing(dp(c, 2), 1f);
        t.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        return t;
    }

    /** 正文段落（关于页用） */
    static View body(Context c, String s) {
        TextView t = DualUi.label(c, s, 14, PanelTheme.sub(c));
        t.setLineSpacing(dp(c, 3), 1f);
        t.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        return t;
    }

    // ───────── 卡片 ─────────

    /** 圆角卡片。玻璃模式走 DualUi.surface；纯色模式用面板样式的底色加一圈淡描边 */
    static LinearLayout card(Context c) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(cardBg(c));
        col.setClipToOutline(true);
        col.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        return col;
    }

    private static Drawable cardBg(Context c) {
        if (PanelTheme.isGlass(c)) return DualUi.surface(PanelTheme.glassTint(c), 16, c);
        GradientDrawable g = new GradientDrawable();
        g.setColor(PanelTheme.surface(c));
        g.setCornerRadius(dp(c, 16));
        g.setStroke(Math.max(1, dp(c, 1)), PanelTheme.isLight(c) ? 0x12000000 : 0x14FFFFFF);
        return g;
    }

    /** 卡片里的行与行之间加一条左侧缩进的细线 */
    static void addRow(LinearLayout card, View row) {
        Context c = card.getContext();
        if (card.getChildCount() > 0) {
            View d = new View(c);
            d.setBackgroundColor(PanelTheme.divider(c));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 0.6f)));
            lp.leftMargin = dp(c, 16);
            card.addView(d, lp);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    // ───────── 行 ─────────

    private static Drawable pressed(Context c) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(PanelTheme.hover(c)));
        sl.addState(new int[]{}, new ColorDrawable(0));
        return sl;
    }

    private static LinearLayout titleColumn(Context c, String title, String sub, int titleColor) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = DualUi.label(c, title, 16, titleColor);
        t.setLineSpacing(dp(c, 1), 1f);
        col.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = DualUi.label(c, sub, 13, PanelTheme.sub(c));
            s.setLineSpacing(dp(c, 2), 1f);
            s.setPadding(0, dp(c, 3), 0, 0);
            col.addView(s);
        }
        return col;
    }

    /** 一行：左边 标题 + 说明；右边 当前值（强调色）+ 附件（开关 / 对勾 / 箭头）。onClick 为 null 时整行不可点 */
    static LinearLayout row(Context c, String title, String sub, String value, View accessory, final Runnable onClick) {
        return row(c, title, sub, value, accessory, onClick, PanelTheme.text(c));
    }

    /** 同上，标题颜色可指定（红色「清空」等） */
    static LinearLayout row(Context c, String title, String sub, String value, View accessory, final Runnable onClick, int titleColor) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 16), dp(c, 14), dp(c, 12), dp(c, 14));
        row.setMinimumHeight(dp(c, 58));
        row.addView(titleColumn(c, title, sub, titleColor), new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && value.length() > 0) {
            TextView v = DualUi.label(c, value, 14, DualUi.YELLOW);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
            vp.leftMargin = dp(c, 10);
            row.addView(v, vp);
        }
        if (accessory != null) {
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
            ap.leftMargin = dp(c, 8);
            row.addView(accessory, ap);
        }
        if (onClick != null) {
            row.setBackground(pressed(c));
            row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onClick.run(); } });
        }
        return row;
    }

    /** 控件在下面的一行（分段选择 / 滑条）：标题 + 说明 + 控件，右上角是当前值 */
    static View controlRow(Context c, String title, String sub, String value, View control) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(DualUi.label(c, title, 16, PanelTheme.text(c)), new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && value.length() > 0) top.addView(DualUi.label(c, value, 14, DualUi.YELLOW));
        col.addView(top, new LinearLayout.LayoutParams(-1, -2));
        if (sub != null && sub.length() > 0) {
            TextView s = DualUi.label(c, sub, 13, PanelTheme.sub(c));
            s.setLineSpacing(dp(c, 2), 1f);
            s.setPadding(0, dp(c, 3), 0, 0);
            col.addView(s, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(c, 12);
        col.addView(control, cp);
        return col;
    }

    /** 暂不可用：整行变暗，盖一层透明的点击层，点了只提示 */
    static View soon(Context c, View row, final Runnable toast) {
        FrameLayout f = new FrameLayout(c);
        f.addView(row, new FrameLayout.LayoutParams(-1, -2));
        View cover = new View(c);
        cover.setClickable(true);
        cover.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { toast.run(); } });
        f.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        f.setAlpha(0.42f);
        return f;
    }

    // ───────── 附件 ─────────

    /** 行右边的箭头：画出来的细线箭头（不用字符，粗细和大小都能控制） */
    static View chevron(Context c) {
        return new ChevronView(c);
    }

    /** 选中的对勾（强调色）。选中时显示，未选中时占位不显示 */
    static TextView check(Context c, boolean on) {
        TextView t = DualUi.label(c, "✓", 18, DualUi.YELLOW);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        return t;
    }

    /** 细线箭头：两段线，圆头圆角 */
    static final class ChevronView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        ChevronView(Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(dp(c, 2));
            p.setColor(PanelTheme.value(c));
            setLayoutParams(new LinearLayout.LayoutParams(dp(c, 8), dp(c, 14)));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            path.reset();
            path.moveTo(w * 0.22f, h * 0.16f);
            path.lineTo(w * 0.78f, h * 0.5f);
            path.lineTo(w * 0.22f, h * 0.84f);
            cv.drawPath(path, p);
        }
    }
}
