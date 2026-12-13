package com.lucida.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;

/**
 * 切换波浪覆盖层。播放一次，结束后通过 onDone 通知。
 * newPage 传 null = 实时版：revealed 一侧不画截图，GL 层变透明 surface，
 * 扫过的区域直接露出下面真实的界面（可交互），也不再需要截相机画面。
 * 设备不支持 OpenGL ES 3.0 时，调用方要先用 supported() 判断，改走原来的动画。
 */
final class WaveTransitionView extends GLSurfaceView {
    private final WaveRenderer renderer;

    WaveTransitionView(Context c, Bitmap oldPage, Bitmap newPage, float logicalWidth, boolean forward, Runnable onDone) {
        this(c, oldPage, newPage, logicalWidth, forward, onDone, null);
    }

    WaveTransitionView(Context c, Bitmap oldPage, Bitmap newPage, float logicalWidth, boolean forward,
                       Runnable onDone, Runnable onFirstFrame) {
        super(c);
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        setZOrderOnTop(true);
        if (newPage == null) getHolder().setFormat(android.graphics.PixelFormat.TRANSLUCENT);   // 实时版：透明合成到下层
        applyBlurSetting(c);                                  // 设置里的「波浪动效」：微模糊 / 无模糊
        renderer = new WaveRenderer(c, oldPage, newPage, logicalWidth, forward, onDone, onFirstFrame);
        setRenderer(renderer);
        setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }

    /** 中途返回：正在播的话，从当前进度原地倒放（在 GL 线程上执行，播完了就不做任何事） */
    void reverse() {
        queueEvent(new Runnable() { @Override public void run() {
            if (renderer.isWaving()) renderer.toggleMode();
        } });
    }

    /** 播完时最后停在哪一侧（true = 停在故障报告） */
    boolean endedRevealed() { return renderer.endedRevealed(); }

    /** 波浪模式（和苹果同名）："live" = 快速冷启动（实时）；"refract" = 截图折射（静态）。「无」选项已删除，以前存过 none 的当作 live。 */
    static String modeOf(Context c, String key) {
        String v = c.getSharedPreferences("lucida_dual", Context.MODE_PRIVATE).getString(key, "soft");
        return "clear".equals(v) ? "refract" : "live";
    }
    /** 开屏波浪用哪种（设置 → 界面与外观 → 波浪动画 → 开屏波浪动画选择） */
    static String splashMode(Context c) { return modeOf(c, "waveBlur"); }
    /** 应用内其他波浪（设置页 → 故障日记 / 关于 等）用哪种（「其他波浪动画选择」） */
    static String otherMode(Context c) { return modeOf(c, "otherWaveBlur"); }
    /** 「其他波浪动画」开关：关掉后，除开屏外应用内所有波浪都不播，直接切换页面（默认开） */
    static boolean otherOn(Context c) {
        return supported(c) && !"0".equals(c.getSharedPreferences("lucida_dual", Context.MODE_PRIVATE).getString("otherWave", "1"));
    }

    /** 读取设置里的「波浪动效」（存在 lucida_dual 里）：无模糊 → 0.01，否则微模糊 4 */
    static void applyBlurSetting(Context c) {
        String v = c.getSharedPreferences("lucida_dual", Context.MODE_PRIVATE).getString("waveBlur", "soft");
        WaveRenderer.BLUR_R = 0.01;                             // 和苹果一样：没有微模糊，只有折射   // 折射页面模式下，启动画面用 GL 版的无模糊
    }

    /** 设备是否支持 OpenGL ES 3.0 */
    static boolean supported(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        return am != null && am.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
    }
}
