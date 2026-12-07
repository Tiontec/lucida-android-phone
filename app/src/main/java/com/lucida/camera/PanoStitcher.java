package com.lucida.camera;

import java.util.ArrayList;
import java.util.List;

/**
 * 球形全景拼接引擎（3.6.0）。纯 Java，不依赖 Android，所以能在电脑上用合成数据验证数学。
 * 移植自网页版澄影的 makeStitcher（坐标约定、覆盖范围、融合权重、曝光增益、补洞都一样），所以同一组照片和姿态，网页版和这里拼出来一样。
 *
 * 约定：
 *  - 输出是 2:1 等距柱状图 outW × (outW/2)；像素 (x, y) 的经纬度 lon = (x+0.5)/W·2π − π，lat = π/2 − (y+0.5)/H·π；
 *    方向 d = (cos lat·sin lon, sin lat, −cos lat·cos lon)（x 向右，y 向上，相机默认朝 −z）。
 *  - 每张照片有一个旋转 R（9 个数，按行存放）：相机坐标 → 世界坐标；相机朝 −z、x 向右、y 向上。镜头朝向 = R·(0,0,−1)。
 *  - fov = 照片「长边」的视角（度）；短边的视角按像素比例换算（针孔相机）。
 *  - 融合权重 = ((1−x²)(1−y²))²（x、y 是照片里归一化到 −1..1 的坐标）：照片中心权重大，边缘小，接缝处平滑过渡。
 *  - 曝光 / 白平衡：在低分辨率上按重叠区逐通道迭代求每张照片的增益（和网页版一样，限制在 0.7~1.45）。
 *  - 没拍到的地方：先在 16 像素一格的粗网格上扩散填充，再插值回来，不留黑洞（alpha 另外记录「真正拍到」的范围）。
 * 为了省内存，输出按「条带」（一次若干行）累加，不需要整张图大小的浮点缓冲。
 */
final class PanoStitcher {
    private PanoStitcher() {}

    static final class Shot {
        final int w, h;
        final int[] argb;            // w*h，ARGB
        final float[] R;             // 9 个数，相机 → 世界（行存放）
        Shot(int w, int h, int[] argb, float[] R) { this.w = w; this.h = h; this.argb = argb; this.R = R; }
    }

    interface Progress {
        /** 进度 0..1 和一句话；返回 false = 用户取消 */
        boolean update(float frac, String msg);
    }

    static final class Result {
        int w, h;
        int[] argb;                  // 不透明 ARGB；没拍到的区域是填充出来的颜色
        boolean[] known;             // 是否真正拍到（用来算范围；null = 不需要）
        double coverage;             // 拍到的范围占整个球面的比例（按球面积加权）
        float[] gains;               // 每张照片 RGB 三个增益
    }

    static final class Cancelled extends RuntimeException { Cancelled() { super("已取消"); } }

    private static final int LW = 512, LH = 256;           // 求曝光增益用的低分辨率输出

    private static final class Tables {
        final int w, h;
        final float[] sLon, cLon, sLat, cLat;
        Tables(int w, int h) {
            this.w = w; this.h = h;
            sLon = new float[w]; cLon = new float[w]; sLat = new float[h]; cLat = new float[h];
            for (int x = 0; x < w; x++) { double l = (x + .5) / w * 2 * Math.PI - Math.PI; sLon[x] = (float) Math.sin(l); cLon[x] = (float) Math.cos(l); }
            for (int y = 0; y < h; y++) { double a = Math.PI / 2 - (y + .5) / h * Math.PI; sLat[y] = (float) Math.sin(a); cLat[y] = (float) Math.cos(a); }
        }
    }

    private interface Emit { void on(int idx, float px, float py, float w); }

    /** 对第 s 张照片覆盖到的、行号在 [rowLo, rowHi] 内的每个输出像素调用 emit */
    private static void cover(Shot s, double tanL, Tables T, int rowLo, int rowHi, Emit emit) {
        final int fw = s.w, fh = s.h;
        final double tx = fw >= fh ? tanL : tanL * fw / fh, ty = fw >= fh ? tanL * fh / fw : tanL;
        final float[] R = s.R;
        final double half = Math.atan(Math.hypot(tx, ty)) + .02;
        final double cx = -R[2], cy = -R[5], cz = -R[8];
        final double latc = Math.asin(Math.max(-1, Math.min(1, cy))), lonc = Math.atan2(cx, -cz);
        final int w = T.w, h = T.h;
        double la0 = latc - half, la1 = latc + half;
        boolean full = false;
        if (la0 <= -Math.PI / 2 || la1 >= Math.PI / 2) { full = true; la0 = Math.max(la0, -Math.PI / 2); la1 = Math.min(la1, Math.PI / 2); }
        int y0 = Math.max(rowLo, Math.max(0, (int) Math.floor((Math.PI / 2 - la1) / Math.PI * h) - 1));
        int y1 = Math.min(rowHi, Math.min(h - 1, (int) Math.ceil((Math.PI / 2 - la0) / Math.PI * h) + 1));
        int xa = 0, span = w;
        if (!full) {
            double dl = Math.asin(Math.min(1, Math.sin(half) / Math.cos(latc)));
            xa = (int) Math.floor((lonc - dl + Math.PI) / (2 * Math.PI) * w) - 1;
            int xb = (int) Math.ceil((lonc + dl + Math.PI) / (2 * Math.PI) * w) + 1;
            span = Math.min(w, xb - xa + 1);
        }
        final float R0 = R[0], R1 = R[1], R2 = R[2], R3 = R[3], R4 = R[4], R5 = R[5], R6 = R[6], R7 = R[7], R8 = R[8];
        final float sx = (fw - 1) * .5f, sy = (fh - 1) * .5f;
        for (int y = y0; y <= y1; y++) {
            final float dy = T.sLat[y], cl = T.cLat[y];
            for (int k = 0; k < span; k++) {
                int x = xa + k;
                x = ((x % w) + w) % w;
                final float dx = cl * T.sLon[x], dz = -cl * T.cLon[x];
                final float zc = R2 * dx + R5 * dy + R8 * dz;
                if (zc >= -1e-6f) continue;
                final float ix = (float) ((R0 * dx + R3 * dy + R6 * dz) / (-zc) / tx), iy = (float) ((R1 * dx + R4 * dy + R7 * dz) / (-zc) / ty);
                if (ix <= -1f || ix >= 1f || iy <= -1f || iy >= 1f) continue;
                final float wx = 1f - ix * ix, wy = 1f - iy * iy, wt = wx * wy;
                emit.on(y * w + x, (ix + 1f) * sx, (1f - iy) * sy, wt * wt);
            }
        }
    }

    /** 双线性取色，结果放进 o[0..2]（0..255） */
    private static void sample(int[] d, int fw, int fh, float px, float py, float[] o) {
        int x0 = (int) px, y0 = (int) py;
        if (x0 >= fw - 1) x0 = fw - 2;
        if (y0 >= fh - 1) y0 = fh - 2;
        if (x0 < 0) x0 = 0;
        if (y0 < 0) y0 = 0;
        final float fx = px - x0, fy = py - y0;
        final int i = y0 * fw + x0, j = i + fw;
        final float a = (1 - fx) * (1 - fy), b = fx * (1 - fy), c = (1 - fx) * fy, e = fx * fy;
        final int p00 = d[i], p10 = d[i + 1], p01 = d[j], p11 = d[j + 1];
        o[0] = ((p00 >> 16) & 255) * a + ((p10 >> 16) & 255) * b + ((p01 >> 16) & 255) * c + ((p11 >> 16) & 255) * e;
        o[1] = ((p00 >> 8) & 255) * a + ((p10 >> 8) & 255) * b + ((p01 >> 8) & 255) * c + ((p11 >> 8) & 255) * e;
        o[2] = (p00 & 255) * a + (p10 & 255) * b + (p01 & 255) * c + (p11 & 255) * e;
    }

    /** 拼接。fovLongDeg = 照片长边视角（度）；outW = 输出宽度（高度 = 宽度 / 2）。返回的 argb 是 outW × outW/2 */
    static Result stitch(List<Shot> shots, double fovLongDeg, int outW, Progress prog) {
        final int n = shots.size(), outH = outW / 2;
        if (n == 0) throw new IllegalArgumentException("没有照片");
        final double tanL = Math.tan(fovLongDeg * Math.PI / 360);
        if (prog == null) prog = new Progress() { @Override public boolean update(float f, String m) { return true; } };
        check(prog, 0.02f, "准备拼接…");

        // 1) 曝光 / 白平衡增益（低分辨率）
        final float[] gains = solveGains(shots, tanL, prog);

        // 2) 按条带投影并融合
        final Tables T = new Tables(outW, outH);
        final int[] out = new int[outW * outH];
        final boolean[] known = new boolean[outW * outH];
        final int STRIP = Math.max(16, Math.min(128, 4_000_000 / outW));
        final float[] sR = new float[outW * STRIP], sG = new float[outW * STRIP], sB = new float[outW * STRIP], sW = new float[outW * STRIP];
        final float[] px3 = new float[3];
        long knownCount = 0;
        double knownArea = 0;
        for (int ys = 0; ys < outH; ys += STRIP) {
            final int ye = Math.min(outH, ys + STRIP), rows = ye - ys, base = ys * outW;
            java.util.Arrays.fill(sR, 0, rows * outW, 0f); java.util.Arrays.fill(sG, 0, rows * outW, 0f);
            java.util.Arrays.fill(sB, 0, rows * outW, 0f); java.util.Arrays.fill(sW, 0, rows * outW, 0f);
            for (int i = 0; i < n; i++) {
                final Shot s = shots.get(i);
                final float gr = gains[i * 3], gg = gains[i * 3 + 1], gb = gains[i * 3 + 2];
                cover(s, tanL, T, ys, ye - 1, new Emit() {
                    @Override public void on(int idx, float px, float py, float w) {
                        sample(s.argb, s.w, s.h, px, py, px3);
                        final int q = idx - base;
                        sR[q] += w * gr * px3[0]; sG[q] += w * gg * px3[1]; sB[q] += w * gb * px3[2]; sW[q] += w;
                    }
                });
            }
            for (int y = ys; y < ye; y++) {
                double rowArea = Math.cos(Math.PI / 2 - (y + .5) / outH * Math.PI);
                for (int x = 0; x < outW; x++) {
                    final int p = y * outW + x, q = p - base;
                    if (sW[q] > 1e-5f) {
                        final float inv = 1f / sW[q];
                        int r = Math.round(sR[q] * inv), g = Math.round(sG[q] * inv), b = Math.round(sB[q] * inv);
                        r = r < 0 ? 0 : Math.min(255, r); g = g < 0 ? 0 : Math.min(255, g); b = b < 0 ? 0 : Math.min(255, b);
                        out[p] = 0xFF000000 | (r << 16) | (g << 8) | b;
                        known[p] = true; knownCount++; knownArea += rowArea;
                    }
                }
            }
            check(prog, 0.25f + 0.6f * ye / outH, "投影并融合…");
        }
        double totalArea = 0;
        for (int y = 0; y < outH; y++) totalArea += Math.cos(Math.PI / 2 - (y + .5) / outH * Math.PI) * outW;
        // 3) 补洞
        check(prog, 0.9f, "填补空缺…");
        fillHoles(out, known, outW, outH, knownCount);
        check(prog, 1f, "完成");
        Result r = new Result();
        r.w = outW; r.h = outH; r.argb = out; r.known = known; r.gains = gains;
        // knownArea = 已拍到像素的 cos(lat) 之和，totalArea = 所有像素的 cos(lat) 之和，比值 = 球面覆盖率
        r.coverage = totalArea > 0 ? knownArea / totalArea : 0;
        return r;
    }

    /**
     * 把一张照片的姿态绕竖直轴（y）转 dLon 弧度：它看向的方向的经度增加 dLon，纬度不变。
     * 用来让整圈照片的「起点」朝向经度 0（第一张放在全景图正中，和网页版一样）：传 dLon = −起点经度。
     * 世界里一个方向 (sin λ, ·, −cos λ) 的经度加 δ 后变成 x' = x·cosδ − z·sinδ，z' = x·sinδ + z·cosδ，所以矩阵是 [c 0 −s; 0 1 0; s 0 c]。
     * 返回新的 R = Y · R。
     */
    static float[] rotateYaw(float[] R, double dLon) {
        float c = (float) Math.cos(dLon), s = (float) Math.sin(dLon);
        float[] Y = {c, 0, -s, 0, 1, 0, s, 0, c};
        float[] o = new float[9];
        for (int r = 0; r < 3; r++) for (int k = 0; k < 3; k++) o[r * 3 + k] = Y[r * 3] * R[k] + Y[r * 3 + 1] * R[3 + k] + Y[r * 3 + 2] * R[6 + k];
        return o;
    }

    private static void check(Progress p, float f, String m) {
        if (!p.update(f, m)) throw new Cancelled();
    }

    /** 低分辨率上，按重叠区逐通道迭代求每张照片的增益（移植自网页版 solveGains） */
    private static float[] solveGains(List<Shot> shots, double tanL, Progress prog) {
        final int n = shots.size(), N = LW * LH;
        final float[] gains = new float[n * 3];
        java.util.Arrays.fill(gains, 1f);
        if (n < 2) return gains;
        final Tables T = new Tables(LW, LH);
        // 每张照片在低分辨率输出上覆盖到的像素：位置、权重、RGB
        final int[][] idxs = new int[n][];
        final float[][] ws = new float[n][];
        final float[][][] vs = new float[n][3][];
        final float[] px3 = new float[3];
        for (int i = 0; i < n; i++) {
            final Shot s = shots.get(i);
            final List<float[]> acc = new ArrayList<float[]>();
            cover(s, tanL, T, 0, LH - 1, new Emit() {
                @Override public void on(int idx, float px, float py, float w) {
                    sample(s.argb, s.w, s.h, px, py, px3);
                    acc.add(new float[]{idx, w, px3[0], px3[1], px3[2]});
                }
            });
            int m = acc.size();
            idxs[i] = new int[m]; ws[i] = new float[m]; vs[i][0] = new float[m]; vs[i][1] = new float[m]; vs[i][2] = new float[m];
            for (int k = 0; k < m; k++) {
                float[] a = acc.get(k);
                idxs[i][k] = (int) a[0]; ws[i][k] = a[1]; vs[i][0][k] = a[2]; vs[i][1][k] = a[3]; vs[i][2][k] = a[4];
            }
            check(prog, 0.02f + 0.2f * (i + 1) / n, "匹配曝光 / 白平衡…");
        }
        for (int c = 0; c < 3; c++) {
            float[] g = new float[n];
            java.util.Arrays.fill(g, 1f);
            for (int it = 0; it < 6; it++) {
                float[] num = new float[N], den = new float[N];
                byte[] cnt = new byte[N];
                for (int i = 0; i < n; i++) {
                    final int[] id = idxs[i]; final float[] w = ws[i], v = vs[i][c];
                    for (int k = 0; k < id.length; k++) { int p = id[k]; num[p] += w[k] * g[i] * v[k]; den[p] += w[k]; if ((cnt[p] & 255) < 255) cnt[p]++; }
                }
                float[] ng = new float[n];
                for (int i = 0; i < n; i++) {
                    final int[] id = idxs[i]; final float[] w = ws[i], v = vs[i][c];
                    double a = 0, b = 0;
                    for (int k = 0; k < id.length; k++) {
                        int p = id[k];
                        if ((cnt[p] & 255) < 2) continue;
                        double m = num[p] / den[p];
                        a += w[k] * m; b += w[k] * g[i] * v[k];
                    }
                    double r = (b > 1e-6 && a > 1e-6) ? a / b : 1;
                    ng[i] = (float) (g[i] * Math.pow(Math.min(1.5, Math.max(.67, r)), .8));
                }
                double mean = 0;
                for (int i = 0; i < n; i++) mean += ng[i];
                mean /= n;
                for (int i = 0; i < n; i++) g[i] = (float) Math.min(1.45, Math.max(.7, ng[i] / mean));
            }
            for (int i = 0; i < n; i++) gains[i * 3 + c] = g[i];
        }
        return gains;
    }

    /** 没拍到的像素：先在 16×16 的粗网格上做扩散填充，再双线性插回来（经度方向循环，纬度方向夹边） */
    private static void fillHoles(int[] out, boolean[] known, int W, int H, long knownCount) {
        if (knownCount >= (long) W * H) return;
        final int B = 16, bw = (W + B - 1) / B, bh = (H + B - 1) / B;
        float[] cr = new float[bw * bh * 3], ck = new float[bw * bh], cn = new float[bw * bh];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int p = y * W + x, b = (y / B) * bw + (x / B);
            cn[b]++;
            if (known[p]) { ck[b]++; int c = out[p]; cr[b * 3] += (c >> 16) & 255; cr[b * 3 + 1] += (c >> 8) & 255; cr[b * 3 + 2] += c & 255; }
        }
        boolean[] have = new boolean[bw * bh];
        double[] gm = new double[3]; int gc = 0;
        for (int b = 0; b < bw * bh; b++) {
            if (ck[b] > cn[b] * .2f) { have[b] = true; for (int c = 0; c < 3; c++) { cr[b * 3 + c] /= ck[b]; gm[c] += cr[b * 3 + c]; } gc++; }
            else { cr[b * 3] = cr[b * 3 + 1] = cr[b * 3 + 2] = 0; }
        }
        if (gc == 0) return;
        for (int c = 0; c < 3; c++) gm[c] /= gc;
        if (gc < bw * bh) {
            for (int b = 0; b < bw * bh; b++) if (!have[b]) { cr[b * 3] = (float) gm[0]; cr[b * 3 + 1] = (float) gm[1]; cr[b * 3 + 2] = (float) gm[2]; }
            for (int it = 0; it < 220; it++) {
                for (int by = 0; by < bh; by++) for (int bx = 0; bx < bw; bx++) {
                    int b = by * bw + bx;
                    if (have[b]) continue;
                    int l = by * bw + ((bx + bw - 1) % bw), r = by * bw + ((bx + 1) % bw);
                    int u = by > 0 ? (by - 1) * bw + bx : b, d = by < bh - 1 ? (by + 1) * bw + bx : b;
                    for (int c = 0; c < 3; c++) cr[b * 3 + c] = (cr[l * 3 + c] + cr[r * 3 + c] + cr[u * 3 + c] + cr[d * 3 + c]) * .25f;
                }
            }
        }
        for (int y = 0; y < H; y++) {
            float fy = Math.min(bh - 1.001f, Math.max(0f, (y + .5f) / B - .5f));
            int y0 = (int) fy; float ty = fy - y0; int y1 = y0 + 1;
            for (int x = 0; x < W; x++) {
                int p = y * W + x;
                if (known[p]) continue;
                float fx = (x + .5f) / B - .5f; if (fx < 0) fx += bw;
                int x0 = (int) fx, x1 = (x0 + 1) % bw; float tx = fx - x0;
                int rgb = 0xFF000000;
                for (int c = 0; c < 3; c++) {
                    float a = cr[(y0 * bw + x0) * 3 + c] * (1 - tx) + cr[(y0 * bw + x1) * 3 + c] * tx;
                    float b2 = cr[(y1 * bw + x0) * 3 + c] * (1 - tx) + cr[(y1 * bw + x1) * 3 + c] * tx;
                    int v = Math.round(a * (1 - ty) + b2 * ty);
                    v = v < 0 ? 0 : Math.min(255, v);
                    rgb |= v << (16 - 8 * c);
                }
                out[p] = rgb;
            }
        }
    }
}
