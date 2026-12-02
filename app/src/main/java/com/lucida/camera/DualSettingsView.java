package com.lucida.camera;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 「更多设置」整页的容器：页面栈（主页 → 集合页 → 单选列表页），左上角返回，系统返回键先退一页。
 * 页面内容全部来自 SettingsRegistry，画页面的代码在 SettingsPageView.java / SettingsUi.java。
 * 对 Activity 的接口和以前一样：new DualSettingsView(ctx, prefs, host)，作为 overlay 加进 root 即可。
 */
final class DualSettingsView extends FrameLayout {
    interface Host { void onClose(); void onChanged(boolean reconfigure); }

    private final DualPrefs p;
    private final Host host;
    private final SettingsStore store;
    private final List<SettingsPageView> stack = new ArrayList<SettingsPageView>();
    private final FrameLayout pages;
    private final TextView toast;
    private View orderOverlay;
    private int toastGen;
    private boolean animating;
    /** 正在播的覆盖层，以及它是不是前进（前进中途按返回要倒放） */
    private WaveTransitionView waveBox;
    private boolean waveForward;
    /** 「故障报告」页面（用来判断返回时要不要播波浪） */
    private SettingsPageView logPage;

    DualSettingsView(final Context c, final DualPrefs p, final Host host) {
        super(c);
        this.p = p; this.host = host; this.store = new SettingsStore(p);
        setBackgroundColor(PanelTheme.pageBg(c));
        setClickable(true);
        setFocusableInTouchMode(true);

        pages = new FrameLayout(c);
        addView(pages, new FrameLayout.LayoutParams(-1, -1));

        toast = DualUi.label(c, "", 14, PanelTheme.toastText());
        toast.setGravity(Gravity.CENTER);
        toast.setPadding(DualUi.dp(c, 16), DualUi.dp(c, 9), DualUi.dp(c, 16), DualUi.dp(c, 9));
        toast.setBackground(DualUi.surface(PanelTheme.toastBg(), 20, c));
        toast.setAlpha(0f); toast.setVisibility(View.GONE);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = DualUi.dp(c, 66);
        addView(toast, tp);

        SettingsPageView home = new SettingsPageView(this, SettingsPageView.HOME, null);
        stack.add(home);
        pages.addView(home, new FrameLayout.LayoutParams(-1, -1));

        // 系统返回键：先退一页（子页 / 预设顺序），在主页才交给 Activity 关闭整个设置
        setOnKeyListener(new OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent e) {
                if (keyCode != KeyEvent.KEYCODE_BACK) return false;
                if (orderOverlay == null && stack.size() <= 1) return false;
                if (e.getAction() == KeyEvent.ACTION_UP) back();
                return true;
            }
        });
    }

    SettingsStore store() { return store; }

    // ───────────── 给各页用的操作 ─────────────

    /** 设置改了：通知相机界面（reconfigure = 需要重配摄像头） */
    void changed(boolean reconfigure) {
        if (getParent() instanceof android.view.ViewGroup) DualUi.applySkin(getContext(), (android.view.ViewGroup) getParent());
        host.onChanged(reconfigure);
    }

    /** 玻璃 / 平面切换后：所有已打开的页面重画 */
    void refreshAll() {
        setBackgroundColor(PanelTheme.pageBg(getContext()));
        post(new Runnable() { @Override public void run() { if (!stack.isEmpty()) stack.get(stack.size() - 1).rebuild(); } });   // 只重建看得见的那一页；返回时 back() 会重建下面那页
    }

    void toast(String s) {
        final int gen = ++toastGen;
        toast.setText(s);
        toast.setVisibility(View.VISIBLE);
        toast.animate().alpha(1f).setDuration(160).start();
        postDelayed(new Runnable() { @Override public void run() {
            if (gen == toastGen) toast.animate().alpha(0f).setDuration(250).start();
        } }, 1600);
    }

    void push(int kind, String arg) {
        if (animating) return;
        final SettingsPageView from = stack.get(stack.size() - 1);
        final SettingsPageView to = new SettingsPageView(this, kind, arg);
        if (kind == SettingsPageView.PAGE && "log".equals(arg)) {
            logPage = to;
            if (waveOk()) { pushWave(from, to, getWidth(), getHeight()); return; }
        }
        stack.add(to);
        pages.addView(to, new FrameLayout.LayoutParams(-1, -1));
        final float w = Math.max(1, getWidth());
        to.setTranslationX(w);
        animating = true;
        from.animate().translationX(-w / 4f).setDuration(240).start();
        to.animate().translationX(0f).setDuration(240).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { animating = false; from.setTranslationX(0f); to.animate().setListener(null); }
        }).start();
    }

    /** 左上角返回 / 系统返回键：预设顺序页 → 子页 → 关闭设置 */
    void back() {
        if (animating) {                                   // 动画中途按返回：前进中就从当前位置倒放
            if (waveBox != null && waveForward) waveBox.reverse();
            return;
        }
        if (orderOverlay != null) { closeOrder(); return; }
        if (stack.size() <= 1) { host.onClose(); return; }
        final SettingsPageView cur = stack.get(stack.size() - 1);
        if (cur == logPage && waveOk()) { backWave(cur, stack.get(stack.size() - 2), getWidth(), getHeight()); return; }
        final SettingsPageView top = stack.remove(stack.size() - 1);
        final SettingsPageView under = stack.get(stack.size() - 1);
        under.rebuild();                 // 右侧的当前值要刷新
        final float w = Math.max(1, getWidth());
        under.setTranslationX(-w / 4f);
        animating = true;
        under.animate().translationX(0f).setDuration(220).start();
        top.animate().translationX(w).setDuration(220).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { animating = false; pages.removeView(top); }
        }).start();
    }

    // ───── 切换波浪：设置 ⇄ 故障报告（前进 3.62 秒，返回 2.5 秒）─────

    private boolean waveOk() { return WaveTransitionView.supported(getContext()) && getWidth() > 0 && getHeight() > 0; }

    private static Bitmap shot(View v, int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));
        return bm;
    }

    /** 把还没放进页面栈的页面排好版，再截一张图 */
    private static Bitmap shotPage(SettingsPageView pg, int w, int h) {
        pg.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        pg.layout(0, 0, w, h);
        pg.setTranslationX(0f);
        return shot(pg, w, h);
    }

    /** 设置 → 故障报告：播前进波浪，结束后把故障报告页正式放进栈里 */
    /** 设置 → 故障报告（实时版）：故障报告页直接放进栈（不做滑动），覆盖层用设置的截图「收回」，
     *  波浪扫过的地方露出真实的故障报告页。播的过程中按返回，从当前位置倒放（见 back）。 */
    private void pushWave(SettingsPageView from, final SettingsPageView to, int w, int h) {
        final float dens = getResources().getDisplayMetrics().density;
        Bitmap settingsBm = shot(pages, w, h);                       // 现在看到的（设置）：作为波浪要带走的画面
        stack.add(to);
        pages.addView(to, new FrameLayout.LayoutParams(-1, -1));   // 故障报告页直接放好，底下是真实页面
        animating = true;
        waveForward = true;
        final WaveTransitionView[] box = new WaveTransitionView[1];
        box[0] = new WaveTransitionView(getContext(), settingsBm, null, w / dens, true, new Runnable() {
            @Override public void run() {
                removeView(box[0]);
                waveBox = null;
                waveForward = false;
                animating = false;
                if (!box[0].endedRevealed()) {                     // 中途返回倒放到了设置那一侧：故障报告页不要了
                    stack.remove(to);
                    pages.removeView(to);
                    logPage = null;
                }
            } });
        waveBox = box[0];
        addView(box[0], new FrameLayout.LayoutParams(-1, -1));
    }

    /** 故障报告 → 设置（实时版）：故障报告页留在下面，覆盖层从它开始收回，收完露出设置，再把故障报告页移走 */
    private void backWave(final SettingsPageView top, SettingsPageView under, int w, int h) {
        final float dens = getResources().getDisplayMetrics().density;
        under.rebuild();                                             // 右侧的当前值要刷新
        Bitmap settingsBm = shotPage(under, w, h);                   // 要回到的（设置）：作为波浪收回后露出的画面
        animating = true;
        waveForward = false;
        final WaveTransitionView[] box = new WaveTransitionView[1];
        box[0] = new WaveTransitionView(getContext(), settingsBm, null, w / dens, false, new Runnable() {
            @Override public void run() {
                removeView(box[0]);
                waveBox = null;
                stack.remove(top);
                pages.removeView(top);
                logPage = null;
                animating = false;
            } });
        waveBox = box[0];
        addView(box[0], new FrameLayout.LayoutParams(-1, -1));
    }

    void openOrder() {
        if (orderOverlay != null) return;
        final DualOrderView[] ov = new DualOrderView[1];
        ov[0] = new DualOrderView(getContext(), p, "‹ 设置", new Runnable() { @Override public void run() { closeOrder(); } });
        orderOverlay = ov[0];
        addView(ov[0], new FrameLayout.LayoutParams(-1, -1));
    }

    private void closeOrder() {
        if (orderOverlay == null) return;
        removeView(orderOverlay); orderOverlay = null;
        host.onChanged(false);           // 预设顺序可能变了
    }

    // ───────────── 系统栏 / 焦点 ─────────────

    @Override public WindowInsets onApplyWindowInsets(WindowInsets in) {
        int top = in.getSystemWindowInsetTop(), bottom = in.getSystemWindowInsetBottom();
        setPadding(0, top, 0, bottom);
        return super.onApplyWindowInsets(in);
    }

    /** 设置页打开时把窗口刷新率提到这台机器的最高值（120Hz 机型会用 120Hz）；关闭时还原 */
    private void boostRefresh(boolean on) {
        try {
            Context c = getContext();
            if (!(c instanceof android.app.Activity)) return;
            android.app.Activity act = (android.app.Activity) c;
            android.view.WindowManager.LayoutParams a = act.getWindow().getAttributes();
            if (on) {
                float max = 0f;
                for (float r : act.getWindowManager().getDefaultDisplay().getSupportedRefreshRates()) max = Math.max(max, r);
                a.preferredRefreshRate = max;
            } else {
                a.preferredRefreshRate = 0f;
            }
            act.getWindow().setAttributes(a);
        } catch (Throwable ignore) { }
    }

    @Override protected void onDetachedFromWindow() {
        boostRefresh(false);
        super.onDetachedFromWindow();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        boostRefresh(true);
        requestApplyInsets();            // 后加进来的 overlay 要主动要一次系统栏边距
        post(new Runnable() { @Override public void run() { requestFocus(); } });
    }
}
