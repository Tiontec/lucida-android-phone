package com.lucida.camera;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 滤镜影调卡片（多功能面板里点「滤镜影调」打开）：底部抽屉，横向 7 张缩略图（原画面 + 6 个滤镜）。
 * 点一张就生效（预览 / 拍照 / 录像都带上），再点一次别的就换；点外面、点横杠、往下拉都会收起。
 * 缩略图是用一张固定样张算出来的（颜色部分；清晰度 / 颗粒 / 光晕这类空间效果只在真正的画面里有）。
 */
final class DualFilterSheet extends FrameLayout {
    interface Host {
        void onClose();
        /** 正在录像 / 拍实况：不能换滤镜 */
        boolean busy();
        /** 选了第 i 个（0 = 原画面）；Activity 负责写进调色参数并提示 */
        void onPick(int i);
    }

    private static final int GREEN = 0xFF5EE6B0;

    private final Host host;
    private final View dim;
    private final LinearLayout sheet;
    private final TextView desc;
    private final View[] rings;
    private final TextView[] names;
    private final HorizontalScrollView scroll;
    private final int side, bottomBase;
    private int bottomInset;
    private boolean closing, shown;

    DualFilterSheet(final Context c, final Host host) {
        super(c);
        this.host = host;
        setClickable(true);
        side = DualUi.dp(c, 12); bottomBase = DualUi.dp(c, 8);

        dim = new View(c);
        dim.setBackgroundColor(Color.BLACK); dim.setAlpha(0f);
        dim.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { dismiss(); } });
        addView(dim, new FrameLayout.LayoutParams(-1, -1));

        sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bgd = new GradientDrawable();           // 和多功能面板同一个底（毛玻璃开 / 关各一种）
        bgd.setColor(DualUi.glass ? 0xB8121214 : 0xF2161618);
        bgd.setCornerRadius(DualUi.dp(c, 34));
        if (DualUi.glass) bgd.setStroke(Math.max(1, DualUi.dp(c, 1)), 0x59FFFFFF);
        sheet.setBackground(bgd);
        sheet.setClipToOutline(true);
        sheet.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        sheet.setClickable(true);                                 // 点卡片自己不算「点外面」
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        slp.leftMargin = side; slp.rightMargin = side; slp.bottomMargin = bottomBase;
        addView(sheet, slp);

        // 顶部（横杠 + 标题）：往下拉超过一点就收起
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(DualUi.dp(c, 20), DualUi.dp(c, 8), DualUi.dp(c, 20), DualUi.dp(c, 10));
        View grabber = new View(c);
        GradientDrawable gd = new GradientDrawable(); gd.setColor(0x59FFFFFF); gd.setCornerRadius(DualUi.dp(c, 3));
        grabber.setBackground(gd);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(DualUi.dp(c, 40), DualUi.dp(c, 5));
        glp.gravity = Gravity.CENTER_HORIZONTAL; glp.bottomMargin = DualUi.dp(c, 12);
        top.addView(grabber, glp);
        TextView title = DualUi.label(c, "滤镜影调", 17, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        top.addView(title);
        desc = DualUi.label(c, FilterState.cur().desc, 12.5f, 0xA6FFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2); dlp.topMargin = DualUi.dp(c, 3);
        top.addView(desc, dlp);
        top.setOnTouchListener(new OnTouchListener() {
            float y0; boolean drag;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: y0 = e.getRawY(); drag = false; return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - y0;
                        if (dy > 0) { drag = true; sheet.setTranslationY(dy); dim.setAlpha(.12f * Math.max(0f, 1f - dy / (sheet.getHeight() + 1f))); }
                        return true; }
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: {
                        float dy = e.getRawY() - y0;
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && (dy > DualUi.dp(c, 46) || !drag)) dismiss();   // 下拉够远 / 单点横杠都收起
                        else { sheet.animate().translationY(0f).setDuration(200).start(); dim.animate().alpha(.12f).setDuration(200).start(); }
                        return true; }
                }
                return true;
            }
        });
        sheet.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // 横向缩略图
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(DualUi.dp(c, 16), DualUi.dp(c, 6), DualUi.dp(c, 16), DualUi.dp(c, 8));
        int n = FilterState.ITEMS.length;
        rings = new View[n]; names = new TextView[n];
        final int tw = DualUi.dp(c, 96), th = DualUi.dp(c, 128), rad = DualUi.dp(c, 14);
        for (int i = 0; i < n; i++) {
            final int idx = i;
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout box = new FrameLayout(c);
            ImageView img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageBitmap(FilterState.thumb(FilterState.ITEMS[i], 192, 256));
            img.setClipToOutline(true);
            img.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), rad); }
            });
            box.addView(img, new FrameLayout.LayoutParams(tw, th));
            View ring = new View(c);
            GradientDrawable rg = new GradientDrawable(); rg.setColor(Color.TRANSPARENT); rg.setCornerRadius(rad); rg.setStroke(DualUi.dp(c, 3), GREEN);
            ring.setBackground(rg);
            box.addView(ring, new FrameLayout.LayoutParams(tw, th));
            rings[i] = ring;
            card.addView(box, new LinearLayout.LayoutParams(tw, th));
            TextView nm = DualUi.label(c, FilterState.ITEMS[i].name, 12, Color.WHITE);
            nm.setGravity(Gravity.CENTER_HORIZONTAL); nm.setMaxLines(2); nm.setMinHeight(DualUi.dp(c, 32));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(tw, -2); nlp.topMargin = DualUi.dp(c, 7);
            card.addView(nm, nlp);
            names[i] = nm;
            card.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                if (host.busy()) return;
                FilterState.sel = idx;
                host.onPick(idx);
                refresh();
            } });
            card.setOnTouchListener(new OnTouchListener() { @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) v.animate().scaleX(.96f).scaleY(.96f).setDuration(100).start();
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                return false;
            } });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(tw, -2);
            if (i > 0) clp.leftMargin = DualUi.dp(c, 12);
            row.addView(card, clp);
        }
        scroll.addView(row, new FrameLayout.LayoutParams(-2, -2));
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        TextView note = DualUi.label(c, "均为模拟风格，参数仅作建议起点，并非官方滤镜或官方参数。", 11, 0x80FFFFFF);
        note.setGravity(Gravity.CENTER);
        note.setPadding(DualUi.dp(c, 16), DualUi.dp(c, 4), DualUi.dp(c, 16), DualUi.dp(c, 16));
        sheet.addView(note, new LinearLayout.LayoutParams(-1, -2));

        refresh();
        sheet.setVisibility(View.INVISIBLE);
        post(new Runnable() { @Override public void run() { slideIn(); } });
    }

    /** 选中态：绿框 + 绿字 + 上面的说明 */
    private void refresh() {
        int cur = Math.max(0, Math.min(FilterState.ITEMS.length - 1, FilterState.sel));
        for (int i = 0; i < rings.length; i++) {
            boolean on = i == cur;
            rings[i].setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            names[i].setTextColor(on ? GREEN : 0xE6FFFFFF);
            names[i].setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        }
        desc.setText(FilterState.ITEMS[cur].desc);
    }

    private void slideIn() {
        if (shown) return;
        shown = true;
        sheet.setVisibility(View.VISIBLE);
        sheet.setTranslationY(sheet.getHeight() + bottomBase + bottomInset + DualUi.dp(getContext(), 20));
        sheet.animate().translationY(0f).setDuration(380).setInterpolator(new DecelerateInterpolator(2f)).start();
        dim.animate().alpha(.12f).setDuration(300).start();
        // 把选中的那张滚到中间
        scroll.post(new Runnable() { @Override public void run() {
            int cur = Math.max(0, Math.min(FilterState.ITEMS.length - 1, FilterState.sel));
            View card = ((LinearLayout) scroll.getChildAt(0)).getChildAt(cur);
            if (card != null) scroll.scrollTo(Math.max(0, card.getLeft() - (scroll.getWidth() - card.getWidth()) / 2), 0);
        } });
    }

    private void dismiss() {
        if (closing) return;
        closing = true;
        dim.animate().alpha(0f).setDuration(220).start();
        sheet.animate().translationY(sheet.getHeight() + bottomBase + bottomInset + DualUi.dp(getContext(), 20)).setDuration(240)
                .withEndAction(new Runnable() { @Override public void run() { host.onClose(); } }).start();
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets in) {
        bottomInset = in.getSystemWindowInsetBottom();
        FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        int want = Math.max(bottomInset, DualUi.dp(getContext(), 4)) + bottomBase;
        if (slp.bottomMargin != want) { slp.bottomMargin = want; sheet.setLayoutParams(slp); }
        return super.onApplyWindowInsets(in);
    }
}
