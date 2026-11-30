package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * Ramka wokół obrazu i obrys zaokrąglonych rogów. Wszystko w lokalnym układzie obrazu (jak w rendererze):
 * obraz zajmuje prostokąt x0..x1 × y0..y1 w płaszczyźnie z = 0, przód patrzy w +Z. Ramka skaluje się
 * i obraca razem z obrazem, bo leży w tym samym układzie. Poświata jest tylko rysowana – nie oświetla bloków.
 */
public final class FrameRenderer {
    public static final ResourceLocation WHITE = MediaDisplay.id("textures/misc/white.png");
    private static final int ARC_SEGMENTS = 8;
    private static final int MAX_POINTS = 1200;

    private FrameRenderer() {}

    /**
     * Obrys prostokąta z zaokrąglonymi rogami, przeciwnie do ruchu wskazówek zegara (patrząc od przodu),
     * z normalnymi na zewnątrz. Punkt przesunięty o {@code d} wzdłuż normalnej leży na obrysie odsuniętym o d
     * (przy ostrych rogach – z rogiem ściętym pod kątem prostym, jak w ramie obrazu).
     */
    public static final class Path {
        public final float[] x, y, nx, ny, s;
        public final int n;
        public final float length;

        private Path(float[] x, float[] y, float[] nx, float[] ny, float[] s, int n) {
            this.x = x;
            this.y = y;
            this.nx = nx;
            this.ny = ny;
            this.s = s;
            this.n = n;
            this.length = s[n - 1];
        }
    }

    /** Promień rogów w blokach dla obrazu w × h. */
    public static float radius(MediaConfig c, float w, float h) {
        return c.cornerRadius <= 0f ? 0f : c.cornerRadius * Math.min(Math.abs(w), Math.abs(h));
    }

    /**
     * @param step największa odległość między kolejnymi punktami (0 – bez podziału prostych odcinków)
     */
    public static Path outline(float x0, float y0, float x1, float y1, float r, float step) {
        float[] rx = new float[4 * (ARC_SEGMENTS + 3)], ry = new float[rx.length], rnx = new float[rx.length], rny = new float[rx.length];
        int m = 0;
        float[] cornerX = {x1, x1, x0, x0}, cornerY = {y0, y1, y1, y0};
        for (int k = 0; k < 4; k++) {
            float a0 = (-90f + 90f * k) * Mth.DEG_TO_RAD;
            float px = Mth.cos(a0), py = Mth.sin(a0); // normalna krawędzi przed rogiem
            float qx = Mth.cos(a0 + Mth.HALF_PI), qy = Mth.sin(a0 + Mth.HALF_PI); // i po rogu
            if (r > 0f) {
                float cx = cornerX[k] - (px + qx) * r, cy = cornerY[k] - (py + qy) * r;
                for (int j = 0; j <= ARC_SEGMENTS; j++) {
                    float a = a0 + Mth.HALF_PI * j / ARC_SEGMENTS;
                    float ca = Mth.cos(a), sa = Mth.sin(a);
                    rx[m] = cx + ca * r; ry[m] = cy + sa * r; rnx[m] = ca; rny[m] = sa; m++;
                }
            } else {
                rx[m] = cornerX[k]; ry[m] = cornerY[k]; rnx[m] = px; rny[m] = py; m++;
                rx[m] = cornerX[k]; ry[m] = cornerY[k]; rnx[m] = px + qx; rny[m] = py + qy; m++;
                rx[m] = cornerX[k]; ry[m] = cornerY[k]; rnx[m] = qx; rny[m] = qy; m++;
            }
        }
        // Zamknięcie: powrót do pierwszego punktu (dolna krawędź).
        rx[m] = rx[0]; ry[m] = ry[0]; rnx[m] = rnx[0]; rny[m] = rny[0]; m++;

        float perimeter = 0f;
        for (int i = 1; i < m; i++) perimeter += (float) Math.hypot(rx[i] - rx[i - 1], ry[i] - ry[i - 1]);
        if (step > 0f) step = Math.max(step, perimeter / (MAX_POINTS - m));
        int total = m;
        if (step > 0f) {
            for (int i = 1; i < m; i++) {
                float d = (float) Math.hypot(rx[i] - rx[i - 1], ry[i] - ry[i - 1]);
                total += Math.max(0, (int) Math.ceil(d / step) - 1);
            }
        }
        float[] x = new float[total], y = new float[total], nx = new float[total], ny = new float[total], s = new float[total];
        int o = 0;
        float acc = 0f;
        for (int i = 0; i < m; i++) {
            if (i > 0) {
                float d = (float) Math.hypot(rx[i] - rx[i - 1], ry[i] - ry[i - 1]);
                int extra = step > 0f ? Math.max(0, (int) Math.ceil(d / step) - 1) : 0;
                for (int e = 1; e <= extra; e++) {
                    float t = (float) e / (extra + 1);
                    x[o] = Mth.lerp(t, rx[i - 1], rx[i]);
                    y[o] = Mth.lerp(t, ry[i - 1], ry[i]);
                    nx[o] = Mth.lerp(t, rnx[i - 1], rnx[i]);
                    ny[o] = Mth.lerp(t, rny[i - 1], rny[i]);
                    s[o] = acc + d * t;
                    o++;
                }
                acc += d;
            }
            x[o] = rx[i]; y[o] = ry[i]; nx[o] = rnx[i]; ny[o] = rny[i]; s[o] = acc;
            o++;
        }
        return new Path(x, y, nx, ny, s, o);
    }

    /** Czy punkt (lokalnie) leży wewnątrz zaokrąglonego prostokąta. */
    public static boolean inside(float px, float py, float x0, float y0, float x1, float y1, float r) {
        if (px < x0 - 1e-4f || px > x1 + 1e-4f || py < y0 - 1e-4f || py > y1 + 1e-4f) return false;
        if (r <= 0f) return true;
        float cx = Mth.clamp(px, x0 + r, x1 - r), cy = Mth.clamp(py, y0 + r, y1 - r);
        float dx = px - cx, dy = py - cy;
        return dx * dx + dy * dy <= r * r * 1.0004f;
    }

    // ------------------------------------------------------------------ ramka

    /** Kolor w punkcie: {@code i} – indeks punktu obrysu, {@code seg} – długość łuku środka odcinka, {@code f} – 0 przy obrazie, 1 na zewnątrz. */
    private interface Shade {
        int argb(int i, float seg, float f);
    }

    /**
     * Rysuje ramkę. {@code front}/{@code back} – które strony rysować; {@code depth} – grubość wytłoczenia
     * (przód ramki w z = depth, tył w z = 0, między nimi ścianki).
     */
    public static void draw(VertexConsumer vc, Matrix4f m, MediaConfig c, float x0, float y0, float x1, float y1,
                            int alpha, boolean front, boolean back, int backAlpha, float depth) {
        float t = c.frameThickness;
        float gap = c.frameGap;
        float w = x1 - x0, h = y1 - y0;
        float r = radius(c, w, h);
        float step = Math.min(t * 0.25f, (2f * (w + h)) / 96f);
        Path p = outline(x0, y0, x1, y1, r, Math.max(step, 0.002f));
        float L = Math.max(p.length, 1e-4f);
        int c1 = c.frameColor1, c2 = c.frameColor2;
        float da = gap, db = gap + t;

        Shade solid1 = (i, seg, f) -> c1;
        anim = c.frameAnim == MediaConfig.ANIM_NONE ? null : new Animator(c, p);
        switch (c.frameStyle) {
            case MediaConfig.FRAME_DOUBLE -> {
                band(vc, m, p, da, da + t * 0.35f, 0f, 0.35f, (i, seg, f) -> c2, alpha, front, back, backAlpha, depth, null);
                band(vc, m, p, da + t * 0.65f, db, 0.65f, 1f, solid1, alpha, front, back, backAlpha, depth, null);
            }
            case MediaConfig.FRAME_GRADIENT -> band(vc, m, p, da, db, 0f, 1f,
                    (i, seg, f) -> mix(c1, c2, 0.5f - 0.5f * Mth.cos(Mth.TWO_PI * p.s[i] / L)), alpha, front, back, backAlpha, depth, null);
            case MediaConfig.FRAME_NEON -> {
                int core = mix(c1, 0xFFFFFF, 0.65f);
                band(vc, m, p, da, da + t * 0.3f, 0f, 0.3f, (i, seg, f) -> withAlpha(c1, 0.45f + 0.55f * f / 0.3f), alpha, front, back, backAlpha, depth, null);
                band(vc, m, p, da + t * 0.3f, da + t * 0.7f, 0.3f, 0.7f, (i, seg, f) -> core, alpha, front, back, backAlpha, depth, null);
                band(vc, m, p, da + t * 0.7f, db, 0.7f, 1f, (i, seg, f) -> withAlpha(c1, 1f - 0.55f * (f - 0.7f) / 0.3f), alpha, front, back, backAlpha, depth, null);
            }
            case MediaConfig.FRAME_DASHED -> {
                float dash = Math.max(t * 2.5f, 0.04f);
                band(vc, m, p, da, db, 0f, 1f, solid1, alpha, front, back, backAlpha, depth,
                        seg -> ((int) Math.floor(seg / dash) & 1) == 0);
            }
            case MediaConfig.FRAME_CORNERS -> {
                float reach = Math.min(w, h) * 0.25f + r;
                band(vc, m, p, da, db, 0f, 1f, solid1, alpha, front, back, backAlpha, depth, seg -> {
                    int i = indexAt(p, seg);
                    float px = p.x[i], py = p.y[i];
                    return Math.min(px - x0, x1 - px) <= reach && Math.min(py - y0, y1 - py) <= reach;
                });
            }
            case MediaConfig.FRAME_METALLIC -> {
                int hi = mix(c1, c2, 0.35f);
                Shade metal = (i, seg, f) -> {
                    float len = (float) Math.sqrt(p.nx[i] * p.nx[i] + p.ny[i] * p.ny[i]);
                    float light = len < 1e-4f ? 0f : (-0.55f * p.nx[i] + 0.83f * p.ny[i]) / len;
                    float k = 0.68f + 0.32f * light;
                    float ridge = 1f - Math.abs(f - 0.5f) * 2f; // jaśniejszy grzbiet w połowie grubości
                    return scale(mix(c1, hi, ridge), k * (0.7f + 0.45f * ridge));
                };
                band(vc, m, p, da, da + t * 0.5f, 0f, 0.5f, metal, alpha, front, back, backAlpha, depth, null);
                band(vc, m, p, da + t * 0.5f, db, 0.5f, 1f, metal, alpha, front, back, backAlpha, depth, null);
            }
            case MediaConfig.FRAME_PIXEL -> {
                float cell = Math.max(t * 0.5f, 0.01f);
                band(vc, m, p, da, da + t * 0.5f, 0f, 0.5f, (i, seg, f) -> (((int) Math.floor(seg / cell)) & 1) == 0 ? c1 : c2,
                        alpha, front, back, backAlpha, depth, null);
                band(vc, m, p, da + t * 0.5f, db, 0.5f, 1f, (i, seg, f) -> (((int) Math.floor(seg / cell)) & 1) == 1 ? c1 : c2,
                        alpha, front, back, backAlpha, depth, null);
            }
            default -> band(vc, m, p, da, db, 0f, 1f, solid1, alpha, front, back, backAlpha, depth, null);
        }

        anim = null;
    }

    /** Siła poświaty (Neon ma ją zawsze). */
    private static float glowOf(MediaConfig c) {
        return c.frameStyle == MediaConfig.FRAME_NEON ? Math.max(c.frameGlow, 0.45f) : c.frameGlow;
    }

    public static boolean hasGlow(MediaConfig c) {
        return c.frameOn && glowOf(c) > 0f;
    }

    /** Poświata wokół ramki – osobno, w typie renderowania bez zapisu głębi, rysowana po obrazie i ramce. */
    public static void drawGlow(VertexConsumer vc, Matrix4f m, MediaConfig c, float x0, float y0, float x1, float y1,
                                int alpha, boolean front, boolean back, int backAlpha, float depth) {
        float glow = glowOf(c);
        if (glow <= 0f) return;
        float t = c.frameThickness;
        float w = x1 - x0, h = y1 - y0;
        float r = radius(c, w, h);
        float step = Math.min(t * 0.25f, (2f * (w + h)) / 96f);
        Path p = outline(x0, y0, x1, y1, r, Math.max(step, 0.002f));
        anim = c.frameAnim == MediaConfig.ANIM_NONE ? null : new Animator(c, p);
        float db = c.frameGap + t;
        float gw = (t + 0.04f) * (0.4f + 2.2f * glow);
        int gc = c.frameStyle == MediaConfig.FRAME_GRADIENT ? mix(c.frameColor1, c.frameColor2, 0.5f) : c.frameColor1;
        float a0 = (0.25f + 0.5f * glow) * (anim == null ? 1f : anim.glowMul());
        int ga = Math.round(alpha * a0), gba = Math.round(backAlpha * a0);
        glowBand(vc, m, p, db, db + gw, gc, ga, gba, front, back, depth);
        anim = null;
    }

    /** Animacja bieżącej ramki (wątek renderowania); null – bez animacji. */
    private static Animator anim;

    /**
     * Animacja ramki z lokalnego zegara – każdy gracz liczy ją u siebie, bez synchronizacji. Zmienia kolor
     * wyliczony przez styl (kształt stylu zostaje), poświata podąża za kolorem.
     */
    private static final class Animator {
        final int type;
        final float time;
        final float dir;
        final int segments, waves;
        final int c1, c2;
        final int[] palette;
        final Path p;
        final float len;

        Animator(MediaConfig c, Path p) {
            this.type = c.frameAnim;
            this.time = (float) ((net.minecraft.Util.getMillis() % 3_600_000L) / 1000.0 * c.frameAnimSpeed);
            this.dir = c.frameAnimReverse ? -1f : 1f;
            this.segments = c.rainbowSegments;
            this.waves = c.rainbowWaves;
            this.c1 = c.frameColor1;
            this.c2 = c.frameColor2;
            this.palette = c.rainbowPalette;
            this.p = p;
            this.len = Math.max(p.length, 1e-4f);
        }

        /** Położenie na obwodzie 0–1 przesuwane w czasie (domyślnie zgodnie z ruchem wskazówek zegara). */
        float phase(float s, float speed) {
            return s / len + dir * time * speed;
        }

        int rainbow(float h) {
            h -= (float) Math.floor(h);
            if (palette.length == 0) return Mth.hsvToRgb(h, 0.85f, 1f) & 0xFFFFFF;
            if (palette.length == 1) return palette[0];
            float x = h * palette.length;
            int a = (int) Math.floor(x) % palette.length;
            return mix(palette[a], palette[(a + 1) % palette.length], x - (float) Math.floor(x));
        }

        float glowMul() {
            return type == MediaConfig.ANIM_PULSE ? pulse() : 1f;
        }

        float pulse() {
            return 0.55f + 0.45f * Mth.sin(Mth.TWO_PI * time * 0.8f);
        }

        int apply(int argb, int i, float seg, float f) {
            int a = argb & 0xFF000000, rgb = argb & 0xFFFFFF;
            float s = p.s[i];
            int out = switch (type) {
                case MediaConfig.ANIM_PULSE -> scale(rgb, 0.45f + 0.75f * pulse());
                case MediaConfig.ANIM_LIGHTS -> {
                    float u = phase(seg, 0.08f) * segments;
                    float k = (float) Math.pow(Math.max(0f, Mth.cos(Mth.TWO_PI * u)), 6);
                    yield mix(scale(rgb, 0.35f), mix(rgb, 0xFFFFFF, 0.5f), k);
                }
                case MediaConfig.ANIM_ALARM -> (((int) Math.floor(time * 2f)) & 1) == 0 ? c1 : c2;
                case MediaConfig.ANIM_RAINBOW_FLOW -> rainbow(phase(s, 0.15f) * waves);
                case MediaConfig.ANIM_RAINBOW_CYCLE -> rainbow(time * 0.2f);
                case MediaConfig.ANIM_RAINBOW_CHASE -> {
                    float u = phase(seg, 0.1f) * segments;
                    yield rainbow((float) Math.floor(u) / segments);
                }
                case MediaConfig.ANIM_RAINBOW_WAVE -> {
                    float u = phase(s, 0.15f) * waves;
                    float bright = 0.65f + 0.35f * Mth.sin(Mth.TWO_PI * (u * 2f + f * 0.5f));
                    yield scale(rainbow(u + f * 0.12f), bright);
                }
                case MediaConfig.ANIM_SHIMMER -> {
                    float u = phase(s, 0.3f);
                    float d = u - Math.round(u); // odległość od pasma połysku (cyklicznie)
                    float k = (float) Math.exp(-(d * d) / 0.0016f);
                    yield mix(rgb, 0xFFFFFF, 0.8f * k);
                }
                default -> rgb;
            };
            return a | (out & 0xFFFFFF);
        }
    }

    private static int shadeAt(Shade shade, int i, float seg, float f) {
        int c = shade.argb(i, seg, f);
        return anim == null ? c : anim.apply(c, i, seg, f);
    }

    private interface SegFilter {
        boolean keep(float seg);
    }

    private static int indexAt(Path p, float seg) {
        int lo = 0, hi = p.n - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (p.s[mid] < seg) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Pas ramki od odsunięcia da do db (z kolorami w wierzchołkach), z przodu, z tyłu i – przy wytłoczeniu – ze ściankami. */
    private static void band(VertexConsumer vc, Matrix4f m, Path p, float da, float db, float fa, float fb, Shade shade, int alpha,
                             boolean front, boolean back, int backAlpha, float depth, SegFilter filter) {
        float span = db - da;
        for (int i = 0; i + 1 < p.n; i++) {
            float seg = (p.s[i] + p.s[i + 1]) * 0.5f;
            if (p.s[i + 1] - p.s[i] < 1e-6f && (p.nx[i] == p.nx[i + 1] && p.ny[i] == p.ny[i + 1])) continue;
            if (filter != null && !filter.keep(seg)) continue;
            int j = i + 1;
            float ax = p.x[i] + p.nx[i] * da, ay = p.y[i] + p.ny[i] * da;
            float bx = p.x[i] + p.nx[i] * db, by = p.y[i] + p.ny[i] * db;
            float cx = p.x[j] + p.nx[j] * db, cy = p.y[j] + p.ny[j] * db;
            float dx = p.x[j] + p.nx[j] * da, dy = p.y[j] + p.ny[j] * da;
            int ca = shadeAt(shade, i, seg, fa), cb = shadeAt(shade, i, seg, fb), cc = shadeAt(shade, j, seg, fb), cd = shadeAt(shade, j, seg, fa);
            if (front) {
                v(vc, m, ax, ay, depth, ca, alpha);
                v(vc, m, bx, by, depth, cb, alpha);
                v(vc, m, cx, cy, depth, cc, alpha);
                v(vc, m, dx, dy, depth, cd, alpha);
            }
            if (back) {
                v(vc, m, dx, dy, 0f, cd, backAlpha);
                v(vc, m, cx, cy, 0f, cc, backAlpha);
                v(vc, m, bx, by, 0f, cb, backAlpha);
                v(vc, m, ax, ay, 0f, ca, backAlpha);
            }
            if (depth > 0f && span > 0f) { // ścianka zewnętrzna i wewnętrzna (obie strony – i tak zasłania je bryła)
                wall(vc, m, bx, by, cx, cy, depth, cb, cc, alpha);
                if (da > 1e-4f) wall(vc, m, ax, ay, dx, dy, depth, ca, cd, alpha);
            }
        }
    }

    private static void glowBand(VertexConsumer vc, Matrix4f m, Path p, float da, float db, int rgb, int alpha, int backAlpha,
                                 boolean front, boolean back, float depth) {
        for (int i = 0; i + 1 < p.n; i++) {
            int j = i + 1;
            float seg = (p.s[i] + p.s[j]) * 0.5f;
            int ci = anim == null ? rgb : anim.apply(rgb, i, seg, 1f) & 0xFFFFFF;
            int cj = anim == null ? rgb : anim.apply(rgb, j, seg, 1f) & 0xFFFFFF;
            float ax = p.x[i] + p.nx[i] * da, ay = p.y[i] + p.ny[i] * da;
            float bx = p.x[i] + p.nx[i] * db, by = p.y[i] + p.ny[i] * db;
            float cx = p.x[j] + p.nx[j] * db, cy = p.y[j] + p.ny[j] * db;
            float dx = p.x[j] + p.nx[j] * da, dy = p.y[j] + p.ny[j] * da;
            if (front) {
                v(vc, m, ax, ay, depth, ci, alpha);
                v(vc, m, bx, by, depth, ci, 0);
                v(vc, m, cx, cy, depth, cj, 0);
                v(vc, m, dx, dy, depth, cj, alpha);
            }
            if (back) {
                v(vc, m, dx, dy, 0f, cj, backAlpha);
                v(vc, m, cx, cy, 0f, cj, 0);
                v(vc, m, bx, by, 0f, ci, 0);
                v(vc, m, ax, ay, 0f, ci, backAlpha);
            }
        }
    }

    private static void wall(VertexConsumer vc, Matrix4f m, float ax, float ay, float bx, float by, float depth, int ca, int cb, int alpha) {
        v(vc, m, ax, ay, 0f, ca, alpha);
        v(vc, m, bx, by, 0f, cb, alpha);
        v(vc, m, bx, by, depth, cb, alpha);
        v(vc, m, ax, ay, depth, ca, alpha);
        v(vc, m, ax, ay, depth, ca, alpha);
        v(vc, m, bx, by, depth, cb, alpha);
        v(vc, m, bx, by, 0f, cb, alpha);
        v(vc, m, ax, ay, 0f, ca, alpha);
    }

    /** {@code argb}: kolor RGB, a w górnym bajcie opcjonalnie mnożnik krycia (0 = pełne). */
    private static void v(VertexConsumer vc, Matrix4f m, float x, float y, float z, int argb, int alpha) {
        int am = argb >>> 24;
        int a = am == 0 ? alpha : alpha * am / 255;
        vc.vertex(m, x, y, z)
                .color((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, Mth.clamp(a, 0, 255))
                .uv(0.5f, 0.5f)
                .uv2(LightTexture.FULL_BRIGHT)
                .endVertex();
    }

    static int mix(int a, int b, float t) {
        t = Mth.clamp(t, 0f, 1f);
        int r = Math.round(Mth.lerp(t, (a >> 16) & 0xFF, (b >> 16) & 0xFF));
        int g = Math.round(Mth.lerp(t, (a >> 8) & 0xFF, (b >> 8) & 0xFF));
        int bl = Math.round(Mth.lerp(t, a & 0xFF, b & 0xFF));
        return (r << 16) | (g << 8) | bl;
    }

    private static int scale(int rgb, float k) {
        int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * k), 0, 255);
        int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * k), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 0xFF) * k), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    /** Kolor z mnożnikiem krycia 0–1 zapisanym w górnym bajcie (patrz {@link #v}). */
    private static int withAlpha(int rgb, float a) {
        int am = Mth.clamp(Math.round(a * 255f), 1, 255);
        return (am << 24) | (rgb & 0xFFFFFF);
    }
}
