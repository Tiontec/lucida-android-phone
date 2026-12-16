// 忠实移植自 dsh-go 的 app/lib/ui/fx/waves/wave_front.dart 与
// distortion_wave_style.dart（上游 Libraries.dev Distortion waves，MIT，
// (c) 2026 Jakub Antalik）。只保留竖向（vertical）一条路径。
package com.littlekenzy.lumencam.wave;

final class WaveMath {
    private WaveMath() {}

    // ---- DistortionWaveStyle.vertical 默认参数（与原文件一致）----
    static final double ANTICIPATION = 0.5;
    static final double TRAVEL = 2.28;
    static final double LAUNCH_GAP = 0;
    static final double LINGER = -0.35;
    static final double RIM_FADE = 3.03;
    static final double RETURN_SPEED = 1.45;
    static final double PULL = 24;
    static final double INHALE = 56;
    static final double GATHER_GLOW = 0.33;
    static final double GATHER_DOTS = 1;
    static final double AMPLITUDE = 34;
    static final double LENS_WIDTH = 150;
    static final double ABERRATION = 0.35; // mode_switch.dart 里从 0.78 调低
    static final double SWELL = 22;
    static final double BLUR = 18;
    static final double BLUR_AHEAD = 90;
    static final double BLUR_BEHIND = 240;
    static final double LEAD = 130;
    static final double TAIL = 300;
    static final double STRENGTH = 0.92;
    static final double RIM_WIDTH = 14;
    static final double RIM_UNEVENNESS = 1;
    static final double RIM_STRENGTH = 0.82;
    static final double RIM_SOFTNESS = 343;
    static final double CORNER_RADIUS = 62;
    static final double RIM_PULSE = 0.6;
    static final double HAIRLINE_WIDTH = 1.5;
    static final double HAIRLINE_OPACITY = 0.9;
    static final double HAIRLINE_WHITE = 0.95;
    static final double HAIRLINE_LINGER = 0.47;
    static final double HAIRLINE_FADE = 3;
    static final double PARTICLE_COUNT = 64;
    static final double PARTICLE_SIZE = 1.8;
    static final double PARTICLE_LIFE = 2.19;
    static final double NEAR_BLUR = 7.0;

    static final double COVER_ZONE = 60.0;
    static final double ARC_SQUASH = 1.4;
    static final double RELEASE = 0.22;
    static final double GATHERED_GLOW_CAP = 0.5;
    static final double OVERSHOOT = 100.0;
    static final double SETTLE_START = 0.2;
    static final double SETTLE_END = 0.55;

    /** 整个过程的秒数（distortion_wave_style.dart duration getter）。 */
    static double duration() {
        return ANTICIPATION + Math.max(
                Math.max(TRAVEL * 0.6, LINGER + RIM_FADE),
                Math.max(LINGER + HAIRLINE_LINGER + HAIRLINE_FADE, PARTICLE_LIFE));
    }

    static double forwardDuration() { return duration(); }
    static double reverseDuration() { return duration() / RETURN_SPEED; }

    /** waveDefaultSource(vertical, size)：底部一个宽按钮。 */
    static float[] defaultSource(float w, float h) {
        return new float[]{20f, h - 92f, w - 40f, 58f}; // x, y, w, h
    }

    static double smooth(double a, double b, double x) {
        double t = (x - a) / (b - a);
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    static double clamp01(double x) { return Math.max(0, Math.min(1, x)); }

    // ---- DistortionWaveEasing：CSS cubic-bezier 同款二分求值 ----
    static final class Bezier {
        private final double x1, y1, x2, y2;
        Bezier(double x1, double y1, double x2, double y2) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
        }
        private double bezierS(double s, double a, double b) {
            double r = 1 - s;
            return 3 * r * r * s * a + 3 * r * s * s * b + s * s * s;
        }
        double call(double x) {
            if (x <= 0) return 0;
            if (x >= 1) return 1;
            double low = 0, high = 1;
            for (int i = 0; i < 24; i++) {
                double s = (low + high) / 2;
                if (bezierS(s, x1, x2) < x) low = s; else high = s;
            }
            return bezierS((low + high) / 2, y1, y2);
        }
    }

    static final Bezier EASING = new Bezier(0.22, 1, 0.36, 1);      // style.easing
    static final Bezier RIM_EASING = new Bezier(0.42, 0, 0.58, 1);  // style.rimEasing

    // ---- WaveFront：progress 的纯函数（可 scrub / 可倒放）----
    static final class WaveFront {
        final float[] origin = new float[2]; // 逻辑像素，y 向下
        final double tilt, spine, radius, moved, squash, time;
        final double energy, swell, gravity, glow;
        final double clearRadius, hairClearRadius, rim;
        final double fallen, sparkle, flying, hold;
        final boolean launched, hasCleared;
        final float srcW, srcH; // 供粒子用

        private WaveFront(float ox, float oy, double tilt, double spine, double radius,
                          double moved, double squash, double time, double energy, double swell,
                          double gravity, double glow, double clearRadius, double hairClearRadius,
                          double rim, double fallen, double sparkle, double flying,
                          boolean launched, boolean hasCleared, float srcW, float srcH, double hold) {
            this.origin[0] = ox; this.origin[1] = oy;
            this.tilt = tilt; this.spine = spine; this.radius = radius; this.moved = moved;
            this.squash = squash; this.time = time; this.energy = energy; this.swell = swell;
            this.gravity = gravity; this.glow = glow;
            this.clearRadius = clearRadius; this.hairClearRadius = hairClearRadius;
            this.rim = rim; this.fallen = fallen; this.sparkle = sparkle; this.flying = flying;
            this.launched = launched; this.hasCleared = hasCleared;
            this.srcW = srcW; this.srcH = srcH; this.hold = hold;
        }

        static WaveFront of(double progress, float[] source, float sizeW, float sizeH) {
            double duration = duration();
            double t = clamp01(progress) * duration;
            double sinceLaunch = t - ANTICIPATION;
            double gathered = smooth(0, Math.max(ANTICIPATION, 0.001), t);
            double x = clamp01(sinceLaunch / TRAVEL);
            double moved = EASING.call(x);

            double fullSquash = ARC_SQUASH;
            float sx = source[0], sy = source[1], sw = source[2], sh = source[3];
            double startRadius = Math.min(sw, sh) / 2;
            double length = sw; // vertical: 长边是宽
            double startSpine = Math.max(0, length / 2 - startRadius);
            double cx = sx + sw / 2, cy = sy + sh / 2;
            double opening = smooth(0, 0.45, moved);

            // reach：前缘离开视图最远角时的半径（tilt=0，无 lean）
            double reach = 0;
            double[][] corners = {{0,0},{sizeW,0},{0,sizeH},{sizeW,sizeH}};
            for (double[] c : corners) {
                double dx = c[0] - cx, dy = c[1] - cy;
                reach = Math.max(reach, Math.hypot(dx * fullSquash, dy));
            }
            double crossed = reach + (SWELL + COVER_ZONE) * fullSquash;
            double settling = 1 - smooth(SETTLE_START, SETTLE_END, x);

            double launchRadius = startRadius + Math.max(LAUNCH_GAP, 0);
            double radius = sinceLaunch < 0
                    ? launchRadius + INHALE * (1 - gathered)
                    : launchRadius + (crossed + OVERSHOOT - launchRadius) * moved;
            double gatheredGlow = Math.min(GATHERED_GLOW_CAP * Math.max(GATHER_GLOW, 0), 1.0);
            double clearStart = startRadius - RIM_SOFTNESS;
            double clearEnd = reach + (RIM_SOFTNESS + SWELL) * fullSquash;
            double falling = Math.min(t / Math.max(ANTICIPATION, 0.001), 1.0);

            return new WaveFront(
                (float) cx, (float) cy,
                0.0,                                  // tilt（无 lean）
                startSpine * (1 - opening),           // spine
                radius, moved,
                1 + (fullSquash - 1) * smooth(0, 0.5, moved), // squash
                t,
                smooth(0, 0.05, x) * settling,        // energy
                SWELL * smooth(0, 0.3, moved),        // swell
                PULL * gathered * (1 - smooth(0, RELEASE, sinceLaunch)), // gravity
                sinceLaunch < 0
                    ? gatheredGlow * gathered
                    : (gatheredGlow + (1 - gatheredGlow) * smooth(0, 0.07, x)) * settling, // glow
                clearStart + (clearEnd - clearStart) * RIM_EASING.call((sinceLaunch - LINGER) / Math.max(RIM_FADE, 0.01)),
                clearStart + (clearEnd - clearStart) * RIM_EASING.call((sinceLaunch - LINGER - HAIRLINE_LINGER) / Math.max(HAIRLINE_FADE, 0.01)),
                RIM_STRENGTH * smooth(0, 0.1, x) * (1 - smooth(0.9, 1, t / duration)), // rim
                falling * falling,                    // fallen
                smooth(0, Math.max(ANTICIPATION, 0.001) * 0.35, t), // sparkle
                Math.max(sinceLaunch, 0),             // flying
                sinceLaunch > 0,                      // launched
                radius > crossed,                     // hasCleared
                sw, sh,
                0                                     // hold（竖向为 0）
            );
        }
    }

    // ---- WaveRim.lumps：让边缘色厚薄不匀的 7 个鼓包 ----
    static final int RIM_COUNT = 7;

    static void rimLumps(float[] out, double time, float sizeW, float sizeH, double cornerRadius, double pulse) {
        double ex = Math.max(sizeW / 2 - cornerRadius, 0);
        double ey = Math.max(sizeH / 2 - cornerRadius, 0);
        double perimeter = 4 * (ex + ey + 0.5 * Math.PI * cornerRadius);
        for (int i = 0; i < RIM_COUNT; i++) {
            double fi = i;
            double a = hash(fi, 12.9898, 1.3);
            double b = hash(fi, 78.233, 4.1);
            double c = hash(fi, 39.425, 2.7);
            double breath = (0.25 + 0.3 * pulse) * Math.sin(time * (1.1 + 1.2 * a) * (1 + pulse) + fi * 2.4);
            out[i * 3]     = (float) (perimeter * (fi + 0.35 * a) / RIM_COUNT + time * (-22 + 44 * b) * (1 + 2 * pulse));
            out[i * 3 + 1] = (float) (perimeter / RIM_COUNT * (0.2 + 0.25 * c));
            out[i * 3 + 2] = (float) ((0.2 + 2.6 * b) * (1 + breath));
        }
    }

    static double hash(double i, double a, double b) {
        double x = Math.sin(i * a + b) * 43758.5453;
        return x - Math.floor(x);
    }

    // ---- WaveParticle：白色小点（只移植竖向 inflow/outflow 路径）----
    static final class Particle {
        private static final double FAN = 0.22;
        private static final double BOW = 0.3;

        final double index, column, pace, drift, sway, swayRate, twinkleRate, phase;
        final double life, size, brightness, hop, hopOffset, spread;

        private Particle(double index, double column, double pace, double drift, double sway,
                         double swayRate, double twinkleRate, double phase, double life,
                         double size, double brightness, double hop, double hopOffset, double spread) {
            this.index = index; this.column = column; this.pace = pace; this.drift = drift;
            this.sway = sway; this.swayRate = swayRate; this.twinkleRate = twinkleRate;
            this.phase = phase; this.life = life; this.size = size; this.brightness = brightness;
            this.hop = hop; this.hopOffset = hopOffset; this.spread = spread;
        }

        static Particle[] make(int count) {
            Particle[] out = new Particle[count];
            for (int k = 0; k < count; k++) out[k] = makeOne(k);
            return out;
        }

        private static Particle makeOne(int idx) {
            double i = idx + 1;
            double small = scatter(i, 0.5497004779);
            return new Particle(
                i,
                (scatter(i, 0.7548776662) * 2 - 1) * 0.92,              // column
                0.35 + 0.72 * Math.sqrt(scatter(i, 0.8191725134)),      // pace
                15 + 50 * scatter(i, 0.6710436067),                     // drift
                3 + 11 * scatter(i, 0.4142135624),                      // sway
                2.5 + 3.5 * scatter(i, 0.7320508076),                   // swayRate
                8 + 12 * scatter(i, 0.2360679775),                      // twinkleRate
                scatter(i, 0.6180339887) * 2 * Math.PI,                 // phase
                PARTICLE_LIFE * (0.4 + 0.6 * scatter(i, 0.6457513111)), // life
                PARTICLE_SIZE * (0.55 + 0.45 * small * small),          // size
                0.3 + 0.7 * scatter(i, 0.6055512755),                   // brightness
                0.16 + 0.14 * scatter(i, 0.1231056256),                 // hop
                scatter(i, 0.4721359550),                               // hopOffset
                1.0);                                                   // spread
        }

        private static double scatter(double i, double step) { return (i * step) % 1; }

        /** hopAt：第几次跳、跳到哪。 */
        private static double hopAlong(double time, double hop, double hopOffset) {
            double hops = time / hop + hopOffset;
            return hops - Math.floor(hops);
        }

        double opacity(WaveFront front) {
            double twinkle = 0.5 + 0.5 * Math.sin(front.time * twinkleRate + phase);
            double glint = brightness * (0.7 + 0.3 * twinkle);
            if (!front.launched) {
                double along = hopAlong(front.time, hop, hopOffset);
                double hopping = smooth(0, 0.25, along) * (1 - smooth(0.55, 1, along));
                double ending = 1 - smooth(ANTICIPATION * 0.75, ANTICIPATION, front.time);
                return front.sparkle * hopping * ending * glint * GATHER_DOTS;
            }
            double burning = 1 - smooth(life * 0.55, life, front.flying);
            return burning * glint;
        }

        /** point()：竖向（非 ring）路径，逻辑像素。 */
        float[] point(WaveFront front, float[] source) {
            if (!front.launched) return inflow(front, source);
            return outflow(front);
        }

        private float[] inflow(WaveFront front, float[] source) {
            double along = hopAlong(front.time, hop, hopOffset);
            double count = Math.floor(front.time / hop + hopOffset);
            double half = source[2] / 2;
            double face = source[3] / 2;
            // _hash(index, count, 1/2)：沿用 WaveRim 的 hash
            double h1 = hash(index, count, 1);
            double h2 = hash(index, count, 2);
            double x = (h1 * 2 - 1) * (half + 24);
            double nearest = 24 + 30; // particleGap + particleFlight
            double away = nearest + Math.max(150 - nearest, 0) * h2; // particleReach
            double corner = Math.min(source[2], source[3]) / 2;
            double startX = source[0] + source[2] / 2 + x;
            double startY = source[1] + face + away;
            double targetX = source[0] + source[2] / 2 + Math.max(-half + corner, Math.min(x, half - corner));
            double targetY = source[1] + face;
            double dx = targetX - startX, dy = targetY - startY;
            double len = Math.max(Math.hypot(dx, dy), 1);
            double travelled = 30 * along * along; // particleFlight
            return new float[]{(float) (startX + dx / len * travelled), (float) (startY + dy / len * travelled)};
        }

        private float[] outflow(WaveFront front) {
            double start = Math.min(front.srcW, front.srcH) / 2;
            double widening = 1 + FAN * front.moved * pace * spread;
            double swaying = sway * Math.sin(swayRate * front.flying + phase) * Math.min(front.flying / 0.25, 1);
            double x = column * front.srcW / 2 * widening + swaying;
            double height = (start + (front.radius - start) * pace * spread) * (1 - BOW * column * column)
                    + drift * front.flying * spread;
            double cs = Math.cos(front.tilt), sn = Math.sin(front.tilt);
            return new float[]{(float) (front.origin[0] + cs * x + sn * height),
                               (float) (front.origin[1] + sn * x - cs * height)};
        }
    }
}
