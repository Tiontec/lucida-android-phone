package com.lucida.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;

/**
 * 切换波浪覆盖层（设置 ⇄ 故障报告）。播放一次，结束后通过 onDone 通知。
 * 设备不支持 OpenGL ES 3.0 时，调用方要先用 supported() 判断，改走原来的滑动动画。
 */
final class WaveTransitionView extends GLSurfaceView {
    WaveTransitionView(Context c, Bitmap oldPage, Bitmap newPage, float logicalWidth, boolean forward, Runnable onDone) {
        super(c);
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        setZOrderOnTop(true);
        setRenderer(new WaveRenderer(c, oldPage, newPage, logicalWidth, forward, onDone));
        setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }

    /** 设备是否支持 OpenGL ES 3.0 */
    static boolean supported(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        return am != null && am.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
    }
}
