package com.lucida.camera;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * iOS 式缩放展开动画(零依赖、纯 View 体系、minSdk 21+)。
 *
 * 效果:面板卡片从「触发按钮」的位置和大小,弹性放大到它布局里的最终位置;
 *       关闭时原路缩回按钮。等价 iOS「点开 App」那种 zoom 过渡(果冻感来自弹性曲线)。
 *
 * 前提(调用顺序很重要):
 *   1. card 已 addView 到全屏容器,布局参数就是「最终位置」;动画内部会 post 等布局完成再开始。
 *   2. card 的背景最好是 GradientDrawable(圆角动画要改它);没有背景就把 cardBg 传 null。
 *   3. dim 是全屏遮罩 View(通常是加在 overlay 里的纯黑 View,初始 alpha 无所谓)。
 *
 * 用法示例(打开一个多功能面板):
 * ```java
 * // 1) 取触发按钮在容器里的坐标
 * Rect src = new Rect();
 * root.offsetDescendantRectToMyCoords(btnMore, src);
 *
 * // 2) 组装 overlay:全屏遮罩 + 底部卡片
 * FrameLayout overlay = new FrameLayout(context);
 * View dim = new View(context); dim.setBackgroundColor(Color.BLACK);
 * overlay.addView(dim, new FrameLayout.LayoutParams(-1, -1));
 * FrameLayout card = new FrameLayout(context);
 * GradientDrawable bg = new GradientDrawable();
 * bg.setColor(0xF2161618); bg.setCornerRadius(dp(34));
 * card.setBackground(bg);
 * FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(300), Gravity.BOTTOM);
 * lp.leftMargin = dp(12); lp.rightMargin = dp(12); lp.bottomMargin = dp(12);
 * overlay.addView(card, lp);
 * root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
 *
 * // 3) 动画(卡片内容放进 fadeViews 一起延迟淡入;onEnd 可传 null)
 * ZoomSheetAnim.in(card, src, dim, bg, dp(23), dp(34), new View[]{cardInner}, null);
 *
 * // 4) 关闭(动画完成后自己 removeView)
 * ZoomSheetAnim.out(card, src, dim, bg, dp(23), dp(34), new View[]{cardInner},
 *         () -> root.removeView(overlay));
 * ```
 */
public final class ZoomSheetAnim {

    // ── 手感参数(对照 iOS zoom transition,可微调) ──
    public static long IN_MS = 460;       // 展开时长
    public static long OUT_MS = 340;      // 收起时长
    // 曲线：展开 (0.32,0.72)-(0,1)：先快后缓、不过冲、不回弹；收起 (0.4,0)-(1,1)：先缓后快（和调色盘滑入滑出同一套）
    public static final float[] EASE_IN_OUT = {0.32f, 0.72f, 0f, 1f};
    public static final float[] EASE_OUT_PATH = {0.4f, 0f, 1f, 1f};
    public static float DIM_MAX = 0.32f;  // 遮罩最终透明度
    public static float FADE_AT = 0.3f;   // 内容淡入起点(t=0.3 才开始,别让内容在缩放中乱晃)

    private static ValueAnimator running; // 防重入:同一时间只跑一段动画
    private static float lastT = 1f;      // 当前动画进度（0=按钮，1=最终位置）：被打断时从这里反向，不跳回起点

    private ZoomSheetAnim() {}

    /** 展开。cornerStart = 触发按钮的圆角(圆形按钮 = 半径),cornerEnd = 卡片最终圆角。 */
    public static void in(final View card, final Rect source, final View dim,
                          final GradientDrawable cardBg, final int cornerStart, final int cornerEnd,
                          final View[] fadeViews, final Runnable onEnd) {
        card.post(new Runnable() { @Override public void run() {
            // 必须写类名：匿名 Runnable 自己有无参 run()，不加类名 javac 会把它当成这个无参 run() 而报参数不匹配
            ZoomSheetAnim.run(card, source, dim, cardBg, cornerStart, cornerEnd, fadeViews, onEnd, true);
        } });
    }

    /** 展开（立即开始）：调用方保证 card 已经布局完成（例如在 OnPreDrawListener 里），第一帧就是按钮大小，不会闪一下整张卡片。 */
    public static void inNow(View card, Rect source, View dim, GradientDrawable cardBg,
                             int cornerStart, int cornerEnd, View[] fadeViews, Runnable onEnd) {
        run(card, source, dim, cardBg, cornerStart, cornerEnd, fadeViews, onEnd, true);
    }

    /** 收起。onEnd 里再做 removeView / 打开下一个面板。 */
    public static void out(final View card, final Rect source, final View dim,
                           final GradientDrawable cardBg, final int cornerStart, final int cornerEnd,
                           final View[] fadeViews, final Runnable onEnd) {
        card.post(new Runnable() { @Override public void run() {
            ZoomSheetAnim.run(card, source, dim, cardBg, cornerStart, cornerEnd, fadeViews, onEnd, false);
        } });
    }

    private static void run(final View card, final Rect source, final View dim,
                            final GradientDrawable cardBg, final int cornerStart, final int cornerEnd,
                            final View[] fades, final Runnable onEnd, final boolean expand) {
        // 起点：没有动画在跑 → 展开从按钮(0)、收起从最终位置(1)；有动画在跑被打断 → 从「当前进度」反向，绝不跳回起点
        final boolean interrupted = running != null;
        final float from = interrupted ? lastT : (expand ? 0f : 1f);
        if (running != null) running.cancel();
        if (!interrupted && expand) applyFrame(card, source, dim, cardBg, cornerStart, cornerEnd, fades, 0f);

        final ValueAnimator[] a_ref = new ValueAnimator[1];
        final float to = expand ? 1f : 0f;
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        // 时长按剩余距离折算（只剩一点点就别再跑满整段），但不少于 120ms，避免一闪而过
        float remain = Math.abs(to - from);
        a.setDuration(Math.max(120L, (long) ((expand ? IN_MS : OUT_MS) * remain)));
        float[] c = expand ? EASE_IN_OUT : EASE_OUT_PATH;
        a.setInterpolator(new PathInterpolator(c[0], c[1], c[2], c[3]));   // 没有过冲插值器：不会冲过头再弹回
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) {
                float t = (Float) va.getAnimatedValue();
                lastT = t;
                applyFrame(card, source, dim, cardBg, cornerStart, cornerEnd, fades, t);
                // 收起的最后四分之一把卡片本身淡掉：缩到按钮上时「融进」按钮，不是啪地消失；展开时保持不透明
                card.setAlpha(expand ? 1f : Math.max(0f, Math.min(1f, t / 0.25f)));
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(Animator an) {
                if (cancelled) return;          // 被新的动画顶替了：别复位、也别触发 onEnd
                if (running == a_ref[0]) running = null;
                lastT = expand ? 1f : 0f;
                if (expand) {   // 展开结束:把变换彻底清零,交还布局系统
                    card.setAlpha(1f);
                    card.setScaleX(1f); card.setScaleY(1f);
                    card.setTranslationX(0f); card.setTranslationY(0f);
                    if (cardBg != null) cardBg.setCornerRadius(cornerEnd);
                    if (dim != null) dim.setAlpha(DIM_MAX);
                    if (fades != null) for (View v : fades) if (v != null) v.setAlpha(1f);
                }
                if (onEnd != null) onEnd.run();
            }
        });
        a_ref[0] = a;
        running = a;
        a.start();
    }

    /**
     * 核心:把卡片的「视觉矩形」逐帧插值到目标矩形(t:0=贴在按钮上,1=最终位置)。
     * 不改布局、不触发 requestLayout —— 只用 pivot + scale + translation,每帧都是纯绘制,流畅。
     *
     * 数学(在容器坐标系里):
     *   目标视觉矩形 (vx, vy, vw, vh) = lerp(按钮矩形, 卡片布局矩形, t)
     *   sx = vw / W, sy = vh / H;   pivot 固定在「按钮中心」相对卡片的坐标(可以是负数/越界,没关系)
     *   视觉左边 = L − px·(sx−1) + tx  ⇒  tx = vx − L + px·(sx−1);ty 同理
     */
    private static void applyFrame(View card, Rect source, View dim, GradientDrawable cardBg,
                                   int cornerStart, int cornerEnd, View[] fades, float t) {
        float L = card.getLeft(), T = card.getTop(), W = card.getWidth(), H = card.getHeight();
        if (W <= 0 || H <= 0) return;   // 还没布局好,等下一帧

        float vx = source.left    + (L - source.left)    * t;
        float vy = source.top     + (T - source.top)     * t;
        float vw = source.width() + (W - source.width()) * t;
        float vh = source.height()+ (H - source.height())* t;
        float sx = vw / Math.max(1f, W), sy = vh / Math.max(1f, H);
        float px = source.centerX() - L, py = source.centerY() - T;

        card.setPivotX(px); card.setPivotY(py);
        card.setScaleX(sx); card.setScaleY(sy);
        card.setTranslationX(vx - L + px * (sx - 1f));
        card.setTranslationY(vy - T + py * (sy - 1f));

        if (cardBg != null) {
            // 圆角会被 scale 拉扁:想要「视觉圆角」从按钮小圆角长成卡片大圆角,要反向除掉横向缩放
            float vis = cornerStart + (cornerEnd - cornerStart) * t;
            cardBg.setCornerRadius(vis / Math.max(0.05f, sx));
            card.invalidateOutline();   // 卡片用 clipToOutline 裁圆角时，轮廓要每帧刷新，否则圆角停在旧值
            card.invalidate();
        }
        if (dim != null) dim.setAlpha(DIM_MAX * t);
        if (fades != null) {
            float a = Math.max(0f, Math.min(1f, (t - FADE_AT) / (1f - FADE_AT)));
            for (View v : fades) if (v != null) v.setAlpha(a);
        }
    }
}
