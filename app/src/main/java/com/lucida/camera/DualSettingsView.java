package com.lucida.camera;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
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
    // 页面自己带折射（RenderEffect）：共用的折射动画（见 RevealAnimator）
    private final RevealAnimator reveal = new RevealAnimator();
    private SettingsPageView revealPage;
    /** 「故障报告」页面（用来判断返回时要不要播波浪） */
    private SettingsPageView logPage;

    /** 翻页：下面那页退多远（页宽的比例，苹果是约 30%）、前进 / 返回的时长与曲线 */
    private static final float PARALLAX = 0.30f;
    private static final long PUSH_MS = 380, POP_MS = 320;
    private final PathInterpolator slide = new PathInterpolator(0.22f, 1f, 0.36f, 1f);       // 先快后慢，尾巴很柔
    /** 从屏幕左边缘往右拖 = 返回（和苹果的右滑返回一样）；故障报告页除外（它的返回要播波浪，只走按钮） */
    private boolean edgeTracking, edgeDragging;
    private float edgeDownX, edgeDownY;
    private VelocityTracker vt;
    private SettingsPageView dragTop, dragUnder;

    DualSettingsView(final Context c, final DualPrefs p, final Host host) {
        super(c);
        this.p = p; this.host = host; this.store = new SettingsStore(p);
        setBackgroundColor(PanelTheme.pageBg(c));
        setClickable(true);
        setFocusableInTouchMode(true);

        pages = new FrameLayout(c);
        addView(pages, new FrameLayout.LayoutParams(-1, -1));

        toast = DualUi.label(c, "", 13, PanelTheme.toastText());       // 苹果的提示条：13 号、中等粗细、圆角 15、左右 13 上下 7
        toast.setGravity(Gravity.CENTER);
        toast.setTypeface(android.os.Build.VERSION.SDK_INT >= 28 ? android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 500, false) : android.graphics.Typeface.DEFAULT);
        toast.setPadding(DualUi.dp(c, 13), DualUi.dp(c, 7), DualUi.dp(c, 13), DualUi.dp(c, 7));
        toast.setBackground(DualUi.surface(PanelTheme.toastBg(), 15, c));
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
        toast.animate().cancel();
        toast.setVisibility(View.VISIBLE);
        if (toast.getAlpha() < 0.05f) { toast.setAlpha(0f); toast.setScaleX(0.86f); toast.setScaleY(0.86f); }      // 从小一点弹出来
        android.animation.TimeInterpolator ip;
        if (DualUi.glass) ip = new OvershootInterpolator(2f); else ip = new android.view.animation.DecelerateInterpolator();
        toast.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(DualUi.glass ? 450 : 200).setInterpolator(ip).setListener(null).start();
        postDelayed(new Runnable() { @Override public void run() {
            if (gen != toastGen) return;
            toast.animate().alpha(0f).setDuration(250).setInterpolator(new android.view.animation.LinearInterpolator()).withEndAction(new Runnable() {
                @Override public void run() { if (gen == toastGen) toast.setVisibility(View.GONE); } }).start();
        } }, 1600);
    }

    void push(int kind, String arg) {
        if (animating) return;
        final SettingsPageView from = stack.get(stack.size() - 1);
        final SettingsPageView to = new SettingsPageView(this, kind, arg);
        if (kind == SettingsPageView.PAGE && ("log".equals(arg) || "about".equals(arg))) {
            logPage = to;
            if (waveOk()) { pushWave(from, to, getWidth(), getHeight(), "about".equals(arg) ? ABOUT_KEY : null); return; }
        }
        stack.add(to);
        pages.addView(to, new FrameLayout.LayoutParams(-1, -1));
        final float w = Math.max(1, getWidth());
        to.setTranslationX(w);
        animating = true;
        from.animate().translationX(-w * PARALLAX).setDuration(PUSH_MS).setInterpolator(slide).start();
        to.animate().translationX(0f).setDuration(PUSH_MS).setInterpolator(slide).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { animating = false; from.setTranslationX(0f); to.animate().setListener(null); }
        }).start();
    }

    /** 左上角返回 / 系统返回键：预设顺序页 → 子页 → 关闭设置 */
    void back() {
        if (animating) {                                   // 动画中途按返回：前进中就从当前位置倒放
            if (reveal.isRunning() && waveForward) reverseReveal();     // 折射版前进中途返回：从当前位置倒放
            else if (waveBox != null && waveForward) waveBox.reverse();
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
        under.setTranslationX(-w * PARALLAX);
        animating = true;
        under.animate().translationX(0f).setDuration(POP_MS).setInterpolator(slide).start();
        top.animate().translationX(w).setDuration(POP_MS).setInterpolator(slide).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { animating = false; pages.removeView(top); }
        }).start();
    }

    // ───────────── 左边缘右滑返回 ─────────────

    /** 现在能不能用边缘右滑返回：至少有两页、没在动画、没开预设顺序 / 波浪、当前页不是故障报告 */
    private boolean canEdgeSwipe() {
        return stack.size() > 1 && !animating && orderOverlay == null && waveBox == null && stack.get(stack.size() - 1) != logPage;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (edgeDragging) return true;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            edgeTracking = canEdgeSwipe() && e.getX() < DualUi.dp(getContext(), 24);
            edgeDownX = e.getX(); edgeDownY = e.getY();
            if (edgeTracking) { if (vt != null) vt.recycle(); vt = VelocityTracker.obtain(); vt.addMovement(e); }
        } else if (edgeTracking && a == MotionEvent.ACTION_MOVE) {
            vt.addMovement(e);
            float dx = e.getX() - edgeDownX, dy = Math.abs(e.getY() - edgeDownY);
            int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (dx > slop && dx > dy * 1.2f) { startEdgeDrag(); return true; }
            if (dy > slop * 2) edgeTracking = false;
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            edgeTracking = false;
        }
        return false;
    }

    private void startEdgeDrag() {
        edgeDragging = true; animating = true;
        dragTop = stack.get(stack.size() - 1);
        dragUnder = stack.get(stack.size() - 2);
        dragUnder.rebuild();                                  // 右侧的当前值要刷新
        dragUnder.setTranslationX(-Math.max(1, getWidth()) * PARALLAX);
        requestDisallowInterceptTouchEvent(true);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!edgeDragging) return super.onTouchEvent(e);
        if (vt != null) vt.addMovement(e);
        float w = Math.max(1, getWidth());
        int a = e.getActionMasked();
        float dx = Math.max(0f, Math.min(w, e.getX() - edgeDownX));
        if (a == MotionEvent.ACTION_MOVE) {
            dragTop.setTranslationX(dx);
            dragUnder.setTranslationX(-w * PARALLAX * (1f - dx / w));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            float vx = 0f;
            if (vt != null) { vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
            boolean complete = a == MotionEvent.ACTION_UP && (dx > w * 0.4f || vx > DualUi.dp(getContext(), 700));
            finishEdgeDrag(complete, dx, w);
        }
        return true;
    }

    private void finishEdgeDrag(boolean complete, float dx, final float w) {
        final SettingsPageView top = dragTop, under = dragUnder;
        edgeDragging = false; edgeTracking = false;
        long ms = Math.max(140L, Math.round((complete ? (w - dx) / w : dx / w) * POP_MS));
        if (complete) {
            stack.remove(top);
            under.animate().translationX(0f).setDuration(ms).setInterpolator(slide).start();
            top.animate().translationX(w).setDuration(ms).setInterpolator(slide).setListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { animating = false; pages.removeView(top); top.animate().setListener(null); }
            }).start();
        } else {
            under.animate().translationX(-w * PARALLAX).setDuration(ms).setInterpolator(slide).setListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { animating = false; under.setTranslationX(0f); under.animate().setListener(null); }
            }).start();
            top.animate().translationX(0f).setDuration(ms).setInterpolator(slide).start();
        }
        dragTop = null; dragUnder = null;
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
    /** 关于澄影的截图缓存版本：关于页内容改了，就把它 +1（缓存的截图会重新生成） */
    static final String ABOUT_KEY = "3.3.1-r1";

    /** 截图折射用的「新页」截图：关于页用缓存（内容没改就不重新截） */
    private Bitmap revealShot(SettingsPageView to, int w, int h, String key) {
        java.io.File f = key == null ? null : new java.io.File(getContext().getCacheDir(), "aboutSnapshot-" + key + ".png");
        if (f != null && f.exists()) {
            Bitmap cached = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
            if (cached != null) return cached;
        }
        Bitmap bm = shotPage(to, w, h);
        if (f != null) {
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                bm.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException e) {
                // 存不下就下次再截
            }
        }
        return bm;
    }

    /** 设置 → 故障报告（实时版）：故障报告页直接放进栈（不做滑动），覆盖层用设置的截图「收回」，
     *  波浪扫过的地方露出真实的故障报告页。播的过程中按返回，从当前位置倒放（见 back）。 */
    private void pushWave(SettingsPageView from, final SettingsPageView to, int w, int h, String cacheKey) {
        if (renderMode() && renderPush(to, w, h)) return;          // 设置「页面自己带折射」：走 RenderEffect
        final float dens = getResources().getDisplayMetrics().density;
        String mode = WaveTransitionView.mode(getContext());
        if ("none".equals(mode)) {                                    // 无：没有任何动效，直接切换
            stack.add(to);
            pages.addView(to, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        Bitmap settingsBm = shot(pages, w, h);                       // 现在看到的（设置）：作为波浪要带走的画面
        Bitmap revealedBm = "refract".equals(mode) ? revealShot(to, w, h, cacheKey) : null;   // 截图折射：新页截图
        stack.add(to);
        pages.addView(to, new FrameLayout.LayoutParams(-1, -1));   // 故障报告页直接放好，底下是真实页面
        animating = true;
        waveForward = true;
        final WaveTransitionView[] box = new WaveTransitionView[1];
        box[0] = new WaveTransitionView(getContext(), settingsBm, revealedBm, w / dens, true, new Runnable() {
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
        if (renderMode() && renderBack(top, under, w, h)) return;   // 设置「页面自己带折射」：走 RenderEffect
        final float dens = getResources().getDisplayMetrics().density;
        under.rebuild();                                             // 右侧的当前值要刷新
        String mode = WaveTransitionView.mode(getContext());
        if ("none".equals(mode)) {                                    // 无：直接切换
            stack.remove(top);
            pages.removeView(top);
            logPage = null;
            return;
        }
        Bitmap settingsBm = shotPage(under, w, h);                   // 要回到的（设置）：作为波浪收回后露出的画面
        Bitmap revealedBm = "refract".equals(mode) ? shot(pages, w, h) : null;   // 截图折射：现在看到的故障报告（截图）
        animating = true;
        waveForward = false;
        final WaveTransitionView[] box = new WaveTransitionView[1];
        box[0] = new WaveTransitionView(getContext(), settingsBm, revealedBm, w / dens, false, new Runnable() {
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

    // ───── 页面自己带折射（RenderEffect，Android 13+）：设置 ⇄ 故障报告 ─────

    /** 是否走「页面自己带折射」：设置选的是 render，并且系统是 Android 13 及以上 */
    private boolean renderMode() {
        if (true) return false;   // 页面自己带折射：已按用户要求关闭
        if (android.os.Build.VERSION.SDK_INT < 33) return false;
        String v = getContext().getSharedPreferences("lucida_dual", android.content.Context.MODE_PRIVATE).getString("waveBlur", "soft");
        return "render".equals(v);
    }

    /** 设置 → 故障报告：故障报告页直接放好，折射圆从底部光源长出来。失败返回 false，走普通波浪 */
    private boolean renderPush(final SettingsPageView to, int w, int h) {
        android.graphics.RuntimeShader sh = RevealAnimator.newShader(false);
        if (sh == null) return false;
        float dens = getResources().getDisplayMetrics().density;
        stack.add(to);
        pages.addView(to, new FrameLayout.LayoutParams(-1, -1));
        if (!to.isHardwareAccelerated()) {                 // 不是硬件绘制：折射不会生效，撤掉，走普通波浪
            stack.remove(to);
            pages.removeView(to);
            return false;
        }
        revealPage = to;
        animating = true;
        waveForward = true;
        reveal.run(to, sh, w / 2f, h - 63f * dens, 0f, (float) Math.hypot(w, h),
                (long) (WaveMath.forwardDuration() * 1000), new Runnable() { @Override public void run() {
            waveForward = false; animating = false; revealPage = null; } });
        return true;
    }

    /** 故障报告 → 设置：故障报告页留在下面，折射圆收回到光源，收完移走故障报告页 */
    private boolean renderBack(final SettingsPageView top, SettingsPageView under, int w, int h) {
        android.graphics.RuntimeShader sh = RevealAnimator.newShader(false);
        if (sh == null || !top.isHardwareAccelerated()) return false;
        float dens = getResources().getDisplayMetrics().density;
        under.rebuild();
        animating = true;
        waveForward = false;
        reveal.run(top, sh, w / 2f, h - 63f * dens, (float) Math.hypot(w, h), 0f,
                (long) (WaveMath.reverseDuration() * 1000), new Runnable() { @Override public void run() {
            stack.remove(top); pages.removeView(top); logPage = null;
            animating = false; waveForward = false; } });
        return true;
    }

    /** 折射版前进中途按返回：从当前位置直接倒放回设置 */
    private void reverseReveal() {
        if (!reveal.isRunning()) return;
        final SettingsPageView page = revealPage;
        float cur = reveal.radius();
        long dur = (long) (WaveMath.reverseDuration() * 1000 * (cur / Math.max(1f, reveal.maxR())));
        reveal.run(reveal.view(), reveal.shader(), reveal.cx(), reveal.cy(), cur, 0f, dur, new Runnable() { @Override public void run() {
            if (page != null) { stack.remove(page); pages.removeView(page); }
            logPage = null; animating = false; waveForward = false; revealPage = null; } });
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
