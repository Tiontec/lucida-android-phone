package com.littlekenzy.lumencam.wave;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * 切换波浪（来自 dsh-go 原版着色器 + Dart 时间线移植）。
 * 渲染器只负责画波浪：两张页面截图作为输入，前进 3.62 秒，返回 2.5 秒。
 * 着色器文件放在 assets/shaders/，一字未改。
 */
final class WaveRenderer implements GLSurfaceView.Renderer {
    private static final String ES_HEADER =
        "#version 300 es\n" +
        "precision highp float;\n" +
        "uniform float uViewHpx;\n" +
        "uniform float uPixRatio;\n" +
        "vec2 FlutterFragCoord() {\n" +
        "  return vec2(gl_FragCoord.x, uViewHpx - gl_FragCoord.y) / uPixRatio;\n" +
        "}\n";

        private final Context act;
        private final Bitmap pageOld, pageNew;
        private final Runnable onDone;
        /** 实时版：pageNew 传 null 时为 true —— revealed 一侧不画截图，透出 GL 层下面真实的界面。 */
        private final boolean liveBelow;
        private Runnable onFirstFrame;
        private boolean firstFrameDone, doneFired;
        private final float[] srcRect = new float[4];
        private final float LW;
        private float LH = 916f, pixRatio = 2f;
        private int surfW = 1, surfH = 1;

        // 模式：0 工作 1 酒馆
        private volatile int mode = 0;
        private void finish() {
            if (onDone == null || doneFired) return;
            doneFired = true;
            if (pageOld != null && !pageOld.isRecycled()) pageOld.recycle();      // 播完了，位图不再需要
            if (pageNew != null && !pageNew.isRecycled()) pageNew.recycle();
            new android.os.Handler(android.os.Looper.getMainLooper()).post(onDone);
        }
        private volatile boolean waveActive = false;
        private volatile double waveSign = 1;   // +1 往 1（去酒馆），-1 往 0（回工作）
        private volatile double waveStartP = 0;
        private volatile long waveStartNs;
        private boolean shadersOk = false;

        private int progPlain, progLens, progBand, progBlur, progDots;
        private int[] texSharp = new int[2];   // 0 工作 1 酒馆（2x 逻辑分辨率）
        private int[] texNear = new int[2];    // sigma 7
        private int[] texFar = new int[2];     // sigma 18
        private int[] fboNear = new int[2], fboFar = new int[2], fboTemp = new int[1];
        private int texTemp;
        private int quadVbo, dotVbo;
        private WaveMath.Particle[] particles;
        private float[] lumps = new float[WaveMath.RIM_COUNT * 3];
        private float[] packedPalette = new float[8 * 4 + 4 + 4 + 1];

        private int bw, bh; // 1x 逻辑分辨率

        WaveRenderer(Context a, Bitmap oldPage, Bitmap newPage, float logicalWidth, boolean forward, Runnable onDone) {
            this(a, oldPage, newPage, logicalWidth, forward, onDone, null);
        }

        /** 实时版构造：newPage 传 null（revealed 一侧透出真实界面），onFirstFrame 在第一帧上屏后回调（主线程）。 */
        WaveRenderer(Context a, Bitmap oldPage, Bitmap newPage, float logicalWidth, boolean forward,
                     Runnable onDone, Runnable onFirstFrame) {
            act = a;
            pageOld = oldPage; pageNew = newPage; LW = logicalWidth;
            this.onDone = onDone;
            liveBelow = (newPage == null);
            this.onFirstFrame = onFirstFrame;
            waveSign = forward ? 1 : -1;
            waveStartP = forward ? 0 : 1;
            waveStartNs = System.nanoTime();
            waveActive = true;
            particles = WaveMath.Particle.make((int) WaveMath.PARTICLE_COUNT);
        }

        /** 底部整条区域都能点：命中即直接切换，动画中途再点原地反向。 */
        /** 是否还在播（已经播完就返回 false） */
        boolean isWaving() { return waveActive; }
        /** 最后停在哪一侧：true = 停在故障报告（mode 1），false = 停在设置（mode 0） */
        boolean endedRevealed() { return mode == 1; }

        void onTap(float x, float y) {
            float ly = y / pixRatio;
            if (ly >= LH - 120) toggleMode();
        }

        /** 直接来回切换：空闲时朝另一端播；进行中则从当前进度原地反向。 */
        void toggleMode() {
            double curP;
            if (!waveActive) {
                curP = (mode == 0) ? 0 : 1;
                waveSign = (mode == 0) ? 1 : -1;
            } else {
                double el = (System.nanoTime() - waveStartNs) / 1e9;
                curP = waveStartP + waveSign * el / WaveMath.reverseDuration();
                curP = Math.max(0, Math.min(1, curP));
                waveSign = -waveSign;
            }
            waveStartP = curP;
            waveStartNs = System.nanoTime();
            waveActive = true;
        }

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST);
            GLES30.glDisable(GLES30.GL_CULL_FACE);
            int[] vbo = new int[1];
            GLES30.glGenBuffers(1, vbo, 0);
            quadVbo = vbo[0];
            float[] quad = {-1, -1, 1, -1, -1, 1, 1, 1};
            ByteBuffer bb = ByteBuffer.allocateDirect(quad.length * 4).order(ByteOrder.nativeOrder());
            bb.asFloatBuffer().put(quad);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.length * 4, bb, GLES30.GL_STATIC_DRAW);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
            int[] d = new int[1];
            GLES30.glGenBuffers(1, d, 0);
            dotVbo = d[0];

            String field = readShader("distortion_wave_field.glsl");
            shadersOk = true;
            progPlain = makePlainProgram();
            progBlur = makeBlurProgram();
            progDots = makeDotsProgram();
            progLens = makeWaveProgram("distortion_wave_lens.frag", field, false);
            progBand = makeWaveProgram("distortion_wave_band.frag", field, true);
            if (progLens == 0 || progBand == 0 || progPlain == 0 || progBlur == 0 || progDots == 0) shadersOk = false;
        }

        private String readShader(String name) {
            try {
                InputStream is = act.getAssets().open("shaders/" + name);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                is.close();
                return new String(bo.toByteArray(), "UTF-8");
            } catch (Exception e) {
                return "";
            }
        }

        /** 原文件 → GLES 3.0：去掉 #version 与 flutter include，拼上 field 库。 */
        private String esFragment(String name, String field, boolean withField) {
            String src = readShader(name);
            StringBuilder out = new StringBuilder(ES_HEADER);
            String[] lines = src.split("\n");
            for (String line : lines) {
                String t = line.trim();
                if (t.startsWith("#version")) continue;
                if (t.startsWith("#include <flutter/")) continue;
                if (withField && t.startsWith("#include")) { out.append(field).append('\n'); continue; }
                out.append(line).append('\n');
            }
            return out.toString();
        }

        private int compile(int type, String src) {
            int s = GLES30.glCreateShader(type);
            GLES30.glShaderSource(s, src);
            GLES30.glCompileShader(s);
            int[] ok = new int[1];
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) {
                String log = GLES30.glGetShaderInfoLog(s);
                android.util.Log.e("WaveDemo", "shader error: " + log);
                GLES30.glDeleteShader(s);
                return 0;
            }
            return s;
        }

        private int link(int vs, int fs) {
            int p = GLES30.glCreateProgram();
            GLES30.glAttachShader(p, vs);
            GLES30.glAttachShader(p, fs);
            GLES30.glLinkProgram(p);
            int[] ok = new int[1];
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) {
                android.util.Log.e("WaveDemo", "link error: " + GLES30.glGetProgramInfoLog(p));
                return 0;
            }
            return p;
        }

        private int makeWaveProgram(String name, String field, boolean band) {
            int fs = compile(GLES30.GL_FRAGMENT_SHADER, esFragment(name, field, true));
            if (fs == 0) return 0;
            int vs = compile(GLES30.GL_VERTEX_SHADER,
                "#version 300 es\nin vec2 aPos;\nvoid main(){ gl_Position = vec4(aPos,0.0,1.0); }\n");
            int p = link(vs, fs);
            GLES30.glDeleteShader(vs);
            GLES30.glDeleteShader(fs);
            return p;
        }

        private int makePlainProgram() {
            int vs = compile(GLES30.GL_VERTEX_SHADER,
                "#version 300 es\nin vec2 aPos;\nout vec2 vUV;\n" +
                "void main(){ vUV = vec2(aPos.x*0.5+0.5, 0.5 - aPos.y*0.5); gl_Position = vec4(aPos,0.0,1.0); }\n");
            int fs = compile(GLES30.GL_FRAGMENT_SHADER,
                "#version 300 es\nprecision highp float;\nin vec2 vUV;\nuniform sampler2D uTex;\nuniform float uAlpha;\nout vec4 o;\n" +
                "void main(){ vec4 c = texture(uTex, vUV); o = vec4(c.rgb, c.a * uAlpha); }\n");
            int p = link(vs, fs);
            GLES30.glDeleteShader(vs);
            GLES30.glDeleteShader(fs);
            return p;
        }

        private int makeBlurProgram() {
            int vs = compile(GLES30.GL_VERTEX_SHADER,
                "#version 300 es\nin vec2 aPos;\nout vec2 vUV;\n" +
                "void main(){ vUV = vec2(aPos.x*0.5+0.5, 0.5 - aPos.y*0.5); gl_Position = vec4(aPos,0.0,1.0); }\n");
            int fs = compile(GLES30.GL_FRAGMENT_SHADER,
                "#version 300 es\nprecision highp float;\nin vec2 vUV;\nuniform sampler2D uTex;\n" +
                "uniform vec2 uStep;\nuniform float uW0;\nuniform float uW1;\nuniform float uW2;\nuniform float uW3;\nout vec4 o;\n" +
                // alpha 也要跟着高斯核走：实时版 revealed 一侧是全透明贴图，
                // 模糊副本的 alpha 为 0，镜片着色器就不会在真实界面上盖一层黑幕
                "void main(){\n" +
                "  vec4 s0 = texture(uTex, vUV);\n" +
                "  vec3 a = s0.rgb * uW0;\n" +
                "  float al = s0.a * uW0;\n" +
                "  vec4 s1 = texture(uTex, vUV + uStep); a += s1.rgb * uW1; al += s1.a * uW1;\n" +
                "  vec4 s2 = texture(uTex, vUV - uStep); a += s2.rgb * uW1; al += s2.a * uW1;\n" +
                "  vec4 s3 = texture(uTex, vUV + uStep*2.0); a += s3.rgb * uW2; al += s3.a * uW2;\n" +
                "  vec4 s4 = texture(uTex, vUV - uStep*2.0); a += s4.rgb * uW2; al += s4.a * uW2;\n" +
                "  vec4 s5 = texture(uTex, vUV + uStep*3.0); a += s5.rgb * uW3; al += s5.a * uW3;\n" +
                "  vec4 s6 = texture(uTex, vUV - uStep*3.0); a += s6.rgb * uW3; al += s6.a * uW3;\n" +
                "  o = vec4(a, al);\n}\n");
            int p = link(vs, fs);
            GLES30.glDeleteShader(vs);
            GLES30.glDeleteShader(fs);
            return p;
        }

        private int makeDotsProgram() {
            int vs = compile(GLES30.GL_VERTEX_SHADER,
                "#version 300 es\nin vec2 aPos;\nin float aSize;\nin float aAlpha;\nout float vA;\n" +
                "uniform vec2 uRes;\nuniform float uPR;\n" +
                "void main(){\n" +
                "  float x = aPos.x * uPR;\n" +
                "  float y = aPos.y * uPR;\n" +
                "  gl_Position = vec4(x / uRes.x * 2.0 - 1.0, 1.0 - y / uRes.y * 2.0, 0.0, 1.0);\n" +
                "  gl_PointSize = max(aSize * uPR, 1.0);\n" +
                "  vA = aAlpha;\n}\n");
            int fs = compile(GLES30.GL_FRAGMENT_SHADER,
                "#version 300 es\nprecision highp float;\nin float vA;\nout vec4 o;\n" +
                "void main(){ float d = length(gl_PointCoord - vec2(0.5)); o = vec4(1.0,1.0,1.0, vA * (1.0 - smoothstep(0.32, 0.5, d))); }\n");
            int p = link(vs, fs);
            GLES30.glDeleteShader(vs);
            GLES30.glDeleteShader(fs);
            return p;
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int w, int h) {
            surfW = w;
            surfH = h;
            pixRatio = w / LW;
            LH = h / pixRatio;
            srcRect[0] = 20; srcRect[1] = LH - 92; srcRect[2] = LW - 40; srcRect[3] = 58;
            bw = (int) LW;
            bh = Math.max(1, (int) LH);
            buildTextures();
            buildPalette();
        }

        private int newTex(int w, int h) {
            int[] t = new int[1];
            GLES30.glGenTextures(1, t, 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            return t[0];
        }

        private int newFbo(int tex) {
            int[] f = new int[1];
            GLES30.glGenFramebuffers(1, f, 0);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
            return f[0];
        }

        private void buildTextures() {
            for (int i = 0; i < 2; i++) {
                Bitmap bm = (i == 0) ? pageOld : pageNew;
                if (bm == null || bm.isRecycled()) {      // 位图已回收（例如切后台后 GL 上下文重建）：用透明贴图顶位，不能再读它，否则闪退
                    // 实时版：revealed 一侧用 1×1 全透明贴图顶位，扫过的区域什么都不画，透出真实界面
                    texSharp[i] = newTex(1, 1);
                    ByteBuffer zb = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSharp[i]);
                    GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, zb);
                } else {
                    texSharp[i] = newTex(bm.getWidth(), bm.getHeight());
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSharp[i]);
                    ByteBuffer pb = ByteBuffer.allocateDirect(bm.getByteCount()).order(ByteOrder.nativeOrder());
                    bm.copyPixelsToBuffer(pb);
                    pb.position(0);
                    GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, bm.getWidth(), bm.getHeight(), 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pb);
                    // 不在这里回收：GL 上下文丢失重建时还要再传一次；播完后在 finish() 里统一回收
                }
                texNear[i] = newTex(bw, bh);
                fboNear[i] = newFbo(texNear[i]);
                texFar[i] = newTex(bw, bh);
                fboFar[i] = newFbo(texFar[i]);
            }
            texTemp = newTex(bw, bh);
            fboTemp[0] = newFbo(texTemp);
            blurPage(0);
            blurPage(1);
        }

        /** 两遍高斯：sigma 7 → near，sigma 18 → far（1 逻辑像素刻度）。 */
        /** 模糊半径（像素）：微模糊 4，无模糊 0.01（管线保持不变，只是几乎不模糊）。由 WaveTransitionView 按设置写入。 */
    static volatile double BLUR_R = 4.0;
    private static double nearSigma() { return Math.max(0.01, Math.min(7.0, BLUR_R * 0.4)); }
    private static double farSigma() { return Math.max(0.01, BLUR_R); }

    private void blurPage(int page) {
            blurPass(texSharp[page], fboTemp[0], bw, bh, 1, 0, (float) nearSigma());
            blurPass(texTemp, fboNear[page], bw, bh, 0, 1, (float) nearSigma());
            blurPass(texSharp[page], fboTemp[0], bw, bh, 1, 0, (float) farSigma());
            blurPass(texTemp, fboFar[page], bw, bh, 0, 1, (float) farSigma());
        }

        private void blurPass(int srcTex, int dstFbo, int w, int h, float dx, float dy, float sigma) {
            float step = Math.max(1f, sigma * 0.6f);
            float[] wts = new float[4];
            float sum = 0;
            for (int i = 0; i < 4; i++) { wts[i] = (float) Math.exp(-0.5 * Math.pow(i * step / sigma, 2)); sum += (i == 0 ? wts[i] : wts[i] * 2); }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, dstFbo);
            GLES30.glViewport(0, 0, w, h);
            GLES30.glUseProgram(progBlur);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex);
            setU(progBlur, "uTex", 0);
            GLES30.glUniform2f(loc(progBlur, "uStep"), dx * step / w, dy * step / h);
            GLES30.glUniform1f(loc(progBlur, "uW0"), wts[0] / sum);
            GLES30.glUniform1f(loc(progBlur, "uW1"), wts[1] / sum);
            GLES30.glUniform1f(loc(progBlur, "uW2"), wts[2] / sum);
            GLES30.glUniform1f(loc(progBlur, "uW3"), wts[3] / sum);
            drawQuad(progBlur, "aPos");
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }

        private int loc(int p, String n) { return GLES30.glGetUniformLocation(p, n); }
        private void setU(int p, String n, int v) { GLES30.glUniform1i(loc(p, n), v); }

        private void drawQuad(int prog, String attrib) {
            int al = GLES30.glGetAttribLocation(prog, attrib);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo);
            GLES30.glEnableVertexAttribArray(al);
            GLES30.glVertexAttribPointer(al, 2, GLES30.GL_FLOAT, false, 8, 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glDisableVertexAttribArray(al);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        }

        // ---- 主题色 → OKLab 调色板（fromScheme 的忠实移植，暗色 l=0.7）----
        private void buildPalette() {
            int primary = 0xFF6750A4;
            float[] hsl = rgbToHsl(primary);
            float sat = clamp01(hsl[1] * 0.62f, 0.28f, 0.5f);
            float l = 0.7f;
            float[][] cols = {
                tone(hsl[0], -30, sat * 0.9f, l + 0.06f), tone(hsl[0], 14, sat, l - 0.04f),
                tone(hsl[0], -8, sat * 1.1f, l - 0.08f), tone(hsl[0], 32, sat * 0.85f, l + 0.05f),
                tone(hsl[0], -18, sat, l), tone(hsl[0], 6, sat * 0.9f, l + 0.08f),
                tone(hsl[0], 24, sat * 1.05f, l - 0.03f)
            };
            float[] ahead = tone(hsl[0], -22, sat * 0.8f, l + 0.12f);
            float[] behind = tone(hsl[0], 20, sat * 1.05f, l - 0.12f);
            int base = 0;
            for (int k = 0; k < 8; k++) {
                float[] c = oklab(cols[k % cols.length]);
                packedPalette[base++] = c[0]; packedPalette[base++] = c[1]; packedPalette[base++] = c[2]; packedPalette[base++] = 0;
            }
            float[] a = oklab(ahead), b = oklab(behind);
            packedPalette[base++] = a[0]; packedPalette[base++] = a[1]; packedPalette[base++] = a[2]; packedPalette[base++] = 0;
            packedPalette[base++] = b[0]; packedPalette[base++] = b[1]; packedPalette[base++] = b[2]; packedPalette[base++] = 0;
            packedPalette[base] = cols.length;
        }

        private static float clamp01(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

        private float[] rgbToHsl(int color) {
            float r = ((color >> 16) & 0xFF) / 255f, g = ((color >> 8) & 0xFF) / 255f, b = (color & 0xFF) / 255f;
            float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            float l = (mx + mn) / 2, s = 0, h = 0;
            if (mx != mn) {
                float d = mx - mn;
                s = l > 0.5f ? d / (2 - mx - mn) : d / (mx + mn);
                if (mx == r) h = (g - b) / d + (g < b ? 6 : 0);
                else if (mx == g) h = (b - r) / d + 2;
                else h = (r - g) / d + 4;
                h *= 60;
            }
            return new float[]{h, s, l};
        }

        private float[] tone(float hue, float shift, float s, float li) {
            float h = (hue + shift) % 360;
            if (h < 0) h += 360;
            return hslToRgb(h, clamp01(s, 0, 1), clamp01(li, 0, 1));
        }

        private float[] hslToRgb(float h, float s, float l) {
            float c = (1 - Math.abs(2 * l - 1)) * s;
            float x = c * (1 - Math.abs((h / 60) % 2 - 1));
            float m = l - c / 2;
            float r = 0, g = 0, b = 0;
            if (h < 60) { r = c; g = x; }
            else if (h < 120) { r = x; g = c; }
            else if (h < 180) { g = c; b = x; }
            else if (h < 240) { g = x; b = c; }
            else if (h < 300) { r = x; b = c; }
            else { r = c; b = x; }
            return new float[]{r + m, g + m, b + m};
        }

        /** waveOklab（distortion_wave_style.dart）*/
        private float[] oklab(float[] rgb) {
            double lr = lin(rgb[0]), lg = lin(rgb[1]), lb = lin(rgb[2]);
            double l = Math.cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb);
            double m = Math.cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb);
            double s = Math.cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb);
            return new float[]{
                (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s),
                (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s),
                (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)};
        }

        private static double lin(double c) { return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); }

        // ---- 页面位图（Canvas 绘制，2x 逻辑分辨率）----
        private static final int S = 2;




        // ---- 帧循环 ----
        @Override
        public void onDrawFrame(GL10 gl) {
            // 实时版：清成全透明，扫过的区域才能透出 GL 层下面的真实界面
            GLES30.glViewport(0, 0, surfW, surfH);
            GLES30.glClearColor(0f, 0f, 0f, liveBelow ? 0f : 1f);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            if (!firstFrameDone && onFirstFrame != null) {                       // 第一帧已上屏：回调主线程（撤掉真正的启动画面）
                firstFrameDone = true;
                waveStartNs = System.nanoTime();
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onFirstFrame);
            }
            if (!shadersOk) { drawPlain(texSharp[mode], 1f); finish(); return; }

            double p = 0;
            boolean active = waveActive;
            if (active) {
                double el = (System.nanoTime() - waveStartNs) / 1e9;
                double dur = waveSign > 0 ? WaveMath.forwardDuration() : WaveMath.reverseDuration();   // 前进 3.62s，返回 2.5s
                p = waveStartP + waveSign * el / dur;
                if (waveSign > 0 && p >= 1) { p = 1; waveActive = false; mode = 1; active = false; finish(); }
                else if (waveSign < 0 && p <= 0) { p = 0; waveActive = false; mode = 0; active = false; finish(); }
            }
            if (!active) { drawPlain(texSharp[mode], 1f); return; }

            WaveMath.WaveFront f = WaveMath.WaveFront.of(p, srcRect, LW, LH);
            int contentTex = texSharp[0];   // 工作 = content（被带走的一侧）
            int revealedTex = texSharp[1];  // 酒馆 = revealed（被带来的一侧）
            if (!f.launched) {
                drawPlain(contentTex, 1f);
            } else {
                GLES30.glEnable(GLES30.GL_BLEND);
                // alpha 通道按「覆盖度」合成（rgb 仍是普通 over）：实时版的透明区域
                // 要被系统按 premultiplied 正确合成到下层真实界面上
                GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA,
                                           GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);
                drawLens(revealedTex, texNear[1], texFar[1], f, -1);
                if (!f.hasCleared) drawLens(contentTex, texNear[0], texFar[0], f, 1);
                GLES30.glDisable(GLES30.GL_BLEND);
            }
            drawBand(f);
            drawDots(f);
        }

        private void drawPlain(int tex, float alpha) {
            GLES30.glUseProgram(progPlain);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
            setU(progPlain, "uTex", 0);
            GLES30.glUniform1f(loc(progPlain, "uAlpha"), alpha);
            drawQuad(progPlain, "aPos");
        }

        private void drawLens(int sharp, int near, int far, WaveMath.WaveFront f, float side) {
            GLES30.glUseProgram(progLens);
            GLES30.glUniform1f(loc(progLens, "uViewHpx"), surfH);
            GLES30.glUniform1f(loc(progLens, "uPixRatio"), pixRatio);
            GLES30.glUniform2f(loc(progLens, "uSize"), LW, LH);
            GLES30.glUniform4f(loc(progLens, "uFront"), f.origin[0], f.origin[1], (float) f.spine, (float) f.radius);
            GLES30.glUniform4f(loc(progLens, "uShape"), (float) f.squash, (float) f.time, (float) f.swell, (float) f.tilt);
            GLES30.glUniform4f(loc(progLens, "uMotion"), (float) f.energy, (float) f.gravity, 0, (float) f.hold);
            GLES30.glUniform4f(loc(progLens, "uLens"), (float) WaveMath.AMPLITUDE, (float) WaveMath.LENS_WIDTH, (float) WaveMath.ABERRATION, side);
            GLES30.glUniform4f(loc(progLens, "uBlur"), (float) Math.max(0.01, BLUR_R), (float) WaveMath.BLUR_AHEAD, (float) WaveMath.BLUR_BEHIND, f.launched ? 1 : 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sharp);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, near);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, far);
            setU(progLens, "uSharp", 0);
            setU(progLens, "uNear", 1);
            setU(progLens, "uFar", 2);
            drawQuad(progLens, "aPos");
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        }

        private void drawBand(WaveMath.WaveFront f) {
            GLES30.glUseProgram(progBand);
            GLES30.glUniform1f(loc(progBand, "uViewHpx"), surfH);
            GLES30.glUniform1f(loc(progBand, "uPixRatio"), pixRatio);
            GLES30.glUniform2f(loc(progBand, "uSize"), LW, LH);
            GLES30.glUniform4f(loc(progBand, "uFront"), f.origin[0], f.origin[1], (float) f.spine, (float) f.radius);
            GLES30.glUniform4f(loc(progBand, "uShape"), (float) f.squash, (float) f.time, (float) f.swell, (float) f.tilt);
            GLES30.glUniform4f(loc(progBand, "uGlow"), (float) f.glow, (float) f.rim, (float) f.clearRadius, (float) f.hairClearRadius);
            GLES30.glUniform4f(loc(progBand, "uKind"), 0, (float) f.hold, (float) WaveMath.LEAD, (float) WaveMath.TAIL);
            GLES30.glUniform4f(loc(progBand, "uRimA"), (float) WaveMath.STRENGTH, (float) WaveMath.RIM_WIDTH, (float) WaveMath.RIM_SOFTNESS, (float) WaveMath.CORNER_RADIUS);
            GLES30.glUniform4f(loc(progBand, "uRimB"), (float) WaveMath.RIM_UNEVENNESS, (float) WaveMath.RIM_PULSE, (float) WaveMath.HAIRLINE_WIDTH, (float) WaveMath.HAIRLINE_OPACITY);
            GLES30.glUniform4f(loc(progBand, "uRimC"), (float) WaveMath.HAIRLINE_WHITE, 7, 0, 0);
            int base = 0;
            for (int k = 0; k < 10; k++) {
                int l = loc(progBand, k < 8 ? ("uP" + k) : (k == 8 ? "uAhead" : "uBehind"));
                GLES30.glUniform4f(l, packedPalette[base], packedPalette[base + 1], packedPalette[base + 2], packedPalette[base + 3]);
                base += 4;
            }
            WaveMath.rimLumps(lumps, f.time, LW, LH, WaveMath.CORNER_RADIUS, WaveMath.RIM_PULSE);
            for (int k = 0; k < WaveMath.RIM_COUNT; k++) {
                GLES30.glUniform4f(loc(progBand, "uL" + k), lumps[k * 3], lumps[k * 3 + 1], lumps[k * 3 + 2], 0);
            }
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA); // 预乘输出
            drawQuad(progBand, "aPos");
            GLES30.glDisable(GLES30.GL_BLEND);
        }

        private void drawDots(WaveMath.WaveFront f) {
            FloatBuffer fb = ByteBuffer.allocateDirect(64 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            int n = 0;
            for (int i = 0; i < particles.length; i++) {
                WaveMath.Particle pt = particles[i];
                float op = (float) pt.opacity(f);
                if (op <= 0.003f) continue;
                float[] xy = pt.point(f, srcRect);
                fb.put(n * 4, xy[0]);
                fb.put(n * 4 + 1, xy[1]);
                fb.put(n * 4 + 2, (float) pt.size);
                fb.put(n * 4 + 3, op);
                n++;
            }
            if (n == 0) return;
            GLES30.glUseProgram(progDots);
            GLES30.glUniform2f(loc(progDots, "uRes"), surfW, surfH);
            GLES30.glUniform1f(loc(progDots, "uPR"), pixRatio);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dotVbo);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 16, fb, GLES30.GL_STREAM_DRAW);
            int ap = GLES30.glGetAttribLocation(progDots, "aPos");
            int as = GLES30.glGetAttribLocation(progDots, "aSize");
            int aa = GLES30.glGetAttribLocation(progDots, "aAlpha");
            GLES30.glEnableVertexAttribArray(ap);
            GLES30.glEnableVertexAttribArray(as);
            GLES30.glEnableVertexAttribArray(aa);
            GLES30.glVertexAttribPointer(ap, 2, GLES30.GL_FLOAT, false, 16, 0);
            GLES30.glVertexAttribPointer(as, 1, GLES30.GL_FLOAT, false, 16, 8);
            GLES30.glVertexAttribPointer(aa, 1, GLES30.GL_FLOAT, false, 16, 12);
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, n);
            GLES30.glDisable(GLES30.GL_BLEND);
            GLES30.glDisableVertexAttribArray(ap);
            GLES30.glDisableVertexAttribArray(as);
            GLES30.glDisableVertexAttribArray(aa);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        }
    }
