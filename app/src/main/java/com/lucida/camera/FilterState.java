package com.lucida.camera;

import android.content.SharedPreferences;

/**
 * 滤镜影调：「原画面」+ 6 个模拟风格（数值取自网页版 11.6.x 的 FILTERS，按 -100~+100 刻度）。
 * 与 iOS 的 FilterData.swift 一一对应：同样的 sid、名称、说明、数值（tools/check_filters.py 会比对两端）。
 *
 * 用法：选中的滤镜是全局的（前后摄共用），GradeState.params() 会把它并进着色器那组「滤镜层」参数，
 * 所以预览、拍照、录像（都走同一个 GlComposer）自动都带上滤镜。
 */
final class FilterState {
    private FilterState() {}

    static final class Item {
        final String sid, name, desc;
        final int con, sat, hi, sh, tmp, cl, sp, gr;
        final float hal;
        final float[] tint, shd;
        Item(String sid, String name, String desc, int con, int sat, int hi, int sh, int tmp, int cl, int sp, int gr, float hal, float[] tint, float[] shd) {
            this.sid = sid; this.name = name; this.desc = desc;
            this.con = con; this.sat = sat; this.hi = hi; this.sh = sh; this.tmp = tmp; this.cl = cl; this.sp = sp; this.gr = gr; this.hal = hal;
            this.tint = tint; this.shd = shd;
        }
        boolean isNone() { return "none".equals(sid); }
    }

    private static final float[] Z = {0f, 0f, 0f};

    // 顺序和数值必须与 iOS 的 FilterData.swift、网页版 FILTERS 一致
    static final Item[] ITEMS = {
        new Item("none", "原画面", "不应用滤镜", 0, 0, 0, 0, 0, 0, 0, 0, 0f, Z, Z),
        new Item("leicanat", "徕卡自然纪实", "Leica Natural · 人文、街拍、日常人像", 8, -8, -20, -8, 2, 0, 8, 0, 0f, Z, Z),
        new Item("leicabw", "徕卡黑白", "Leica Monochrom · 黑白人像、建筑、纪实", 22, -100, -15, -18, 0, 12, 0, 10, 0f, Z, Z),
        new Item("portra", "Kodak Portra 400", "人像、奶油肤色、柔和胶片", -10, -8, -25, 12, 4, 0, 0, 12, 0f, Z, Z),
        new Item("classic", "Fujifilm Classic Chrome", "旅行、街拍、青蓝阴影", 12, -18, -15, -8, 0, 0, 0, 6, 0f, new float[]{-.012f, .004f, .012f}, Z),
        new Item("zeiss", "蔡司清透", "Zeiss-inspired Clear · 风景、建筑、清晰通透", 10, 5, -12, 5, 0, 12, 10, 0, 0f, Z, Z),
        new Item("cine800", "CineStill 800T 电影夜景", "夜景、霓虹、城市电影感", 15, 8, -20, -12, 0, 0, 0, 14, .5f, Z, new float[]{-.03f, .02f, .04f}),
    };

    private static final String KEY = "filterSid";

    /** 当前选中的滤镜下标（0 = 原画面）。预览线程会读，界面线程会写 */
    static volatile int sel = 0;

    static Item cur() { return ITEMS[Math.max(0, Math.min(ITEMS.length - 1, sel))]; }
    static boolean on() { return sel > 0 && sel < ITEMS.length; }

    static int indexOf(String sid) {
        for (int i = 0; i < ITEMS.length; i++) if (ITEMS[i].sid.equals(sid)) return i;
        return 0;
    }

    static void load(SharedPreferences sp) { sel = indexOf(sp.getString(KEY, "none")); }
    static void save(SharedPreferences sp) { sp.edit().putString(KEY, cur().sid).apply(); }

    /**
     * 把当前滤镜加进 GradeState 的滤镜层参数（换算方式照抄网页版 filterParamsFor）。
     * k 的顺序：con sat hi sh tmp cl sp gr hal；tint / shd 各 3 个。返回滤镜是否生效。
     */
    static boolean addTo(float[] k, float[] tint, float[] shd) {
        if (!on()) return false;
        Item f = cur();
        k[0] += f.con / 100f;
        k[1] += f.sat / 100f;
        k[2] += f.hi / 100f;
        k[3] += f.sh / 100f;
        k[4] += f.tmp / 100f * 2f;
        k[5] += f.cl / 100f * 1.6f;
        k[6] += f.sp / 100f * 2f;
        k[7] += f.gr / 100f * .35f;
        k[8] += f.hal;
        for (int i = 0; i < 3; i++) { tint[i] += f.tint[i]; shd[i] += f.shd[i]; }
        k[1] = Math.max(-1f, k[1]);            // 饱和度叠加后不能小于 -1（否则颜色会反过来）
        return true;
    }

    // ───────────── 缩略图（CPU 上算一遍滤镜层的颜色部分，用来画卡片上的小图） ─────────────

    private static float lum(float r, float g, float b) { return .2126f * r + .7152f * g + .0722f * b; }
    private static float sstep(float a, float b, float x) { float t = Math.max(0f, Math.min(1f, (x - a) / (b - a))); return t * t * (3f - 2f * t); }
    private static float cl01(float v) { return Math.max(0f, Math.min(1f, v)); }

    /** 对一个像素（0..1）套用滤镜的颜色部分：高光 / 阴影 → 色温 / 色调 → 对比 → 饱和度。清晰度 / 锐度 / 光晕 / 颗粒是空间运算，缩略图不画 */
    static int shade(Item f, float r, float g, float b) {
        if (f != null && !f.isNone()) {
            float[] tint = new float[3], shd = new float[3];
            float con = f.con / 100f, sat = f.sat / 100f, hi = f.hi / 100f, sh = f.sh / 100f, tmp = f.tmp / 100f * 2f;
            for (int i = 0; i < 3; i++) { tint[i] = f.tint[i]; shd[i] = f.shd[i]; }
            float yy = lum(r, g, b), wH = sstep(.45f, 1f, yy), wS = 1f - sstep(0f, .55f, yy);
            float kk = (1f + hi * .5f * wH) * (1f + sh * .8f * wS);
            r *= kk; g *= kk; b *= kk;
            r *= 1f + tmp * .5f; b *= 1f - tmp * .5f;
            r += tint[0] + shd[0] * wS; g += tint[1] + shd[1] * wS; b += tint[2] + shd[2] * wS;
            float kc = 1f + con * .8f;
            r = .5f + (r - .5f) * kc; g = .5f + (g - .5f) * kc; b = .5f + (b - .5f) * kc;
            float y2 = lum(r, g, b), ks = Math.max(0f, 1f + sat);
            r = y2 + (r - y2) * ks; g = y2 + (g - y2) * ks; b = y2 + (b - y2) * ks;
        }
        int R = Math.round(cl01(r) * 255f), G = Math.round(cl01(g) * 255f), B = Math.round(cl01(b) * 255f);
        return 0xFF000000 | (R << 16) | (G << 8) | B;
    }

    /** 样张：天空渐变 + 地面 + 暖色皮肤圆 + 红 / 蓝 / 绿三块色卡 + 一点高光，覆盖高光、阴影、肤色和主要色相 */
    static int scene(float u, float v, int ch) {
        float r, g, b;
        if (v < .58f) {                                       // 天空：上面偏蓝，靠近地平线偏暖
            float t = v / .58f;
            r = .36f + .50f * t; g = .58f + .22f * t; b = .88f - .06f * t;
        } else {                                              // 地面：由亮到暗的绿色
            float t = (v - .58f) / .42f;
            r = .30f - .20f * t; g = .50f - .30f * t; b = .24f - .14f * t;
        }
        float dx = u - .5f, dy = v - .40f;
        if (dx * dx + dy * dy < .020f) { r = .86f; g = .64f; b = .52f; }                     // 皮肤
        if (dx * dx + dy * dy < .020f && dy < -.07f) { r = .22f; g = .15f; b = .12f; }       // 头发
        if (v > .74f && v < .90f) {
            if (u > .08f && u < .26f) { r = .85f; g = .12f; b = .14f; }                     // 红
            else if (u > .40f && u < .60f) { r = .12f; g = .35f; b = .85f; }                // 蓝
            else if (u > .74f && u < .92f) { r = .18f; g = .72f; b = .26f; }                // 绿
        }
        float sx = u - .84f, sy = v - .12f;
        if (sx * sx + sy * sy < .004f) { r = 1f; g = .98f; b = .90f; }                       // 太阳（高光）
        return ch == 0 ? Math.round(r * 255) : ch == 1 ? Math.round(g * 255) : Math.round(b * 255);
    }

    /** 画一张 w×h 的缩略图 */
    static android.graphics.Bitmap thumb(Item f, int w, int h) {
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float u = (x + .5f) / w, v = (y + .5f) / h;
            px[y * w + x] = shade(f, scene(u, v, 0) / 255f, scene(u, v, 1) / 255f, scene(u, v, 2) / 255f);
        }
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        bm.setPixels(px, 0, w, 0, 0, w, h);
        return bm;
    }
}
