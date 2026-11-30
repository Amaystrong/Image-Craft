package com.amaystrong.mediadisplay.client.texture;

import com.mojang.blaze3d.platform.NativeImage;

/**
 * Obrys kształtu obrazu do wytłoczenia (Scale Z): krawędzie między pikselami nieprzezroczystymi a przezroczystymi,
 * scalone w odcinki. Liczony raz na materiał, w wątku dekodowania, z pierwszej klatki. Duże obrazy są
 * próbkowane na siatce najwyżej {@link #MAX_GRID} pól na bok, a gdy krawędzi jest bardzo dużo – rzadziej.
 * <p>
 * Każdy odcinek to 8 liczb: położenie końców (u, v) w zakresie 0–1 (v = 0 u góry obrazu) i współrzędne
 * tekstury obu końców – próbka z piksela tuż wewnątrz kształtu, więc boki mają kolor brzegu obrazu.
 */
public final class ExtrudeShape {
    public static final int MAX_GRID = 1024;
    public static final int MAX_EDGES = 8_192;
    private static final int ALPHA_SOLID = 128;

    /** Prostokąt – obraz bez przezroczystości albo jeszcze niewczytany. */
    public static final ExtrudeShape RECT = new ExtrudeShape(new float[]{
            0, 0, 1, 0, 0, 0.001f, 1, 0.001f,
            1, 0, 1, 1, 0.999f, 0, 0.999f, 1,
            1, 1, 0, 1, 1, 0.999f, 0, 0.999f,
            0, 1, 0, 0, 0.001f, 1, 0.001f, 0}, 4);

    private final float[] edges;
    private final int count;

    private ExtrudeShape(float[] edges, int count) {
        this.edges = edges;
        this.count = count;
    }

    public int count() {
        return count;
    }

    /** Dane odcinka {@code i}: {@code edges[i*8 .. i*8+7]}. */
    public float[] edges() {
        return edges;
    }

    /** Kształt z kanału alfa obrazu (format RGBA). */
    static ExtrudeShape of(NativeImage img) {
        int w = img.getWidth(), h = img.getHeight();
        if (w <= 0 || h <= 0) return RECT;
        int step = Math.max(1, (int) Math.ceil(Math.max(w, h) / (double) MAX_GRID));
        while (true) {
            int gw = Math.max(1, w / step), gh = Math.max(1, h / step);
            boolean[] solid = new boolean[gw * gh];
            boolean anyClear = false;
            for (int gy = 0; gy < gh; gy++) {
                int py = Math.min(h - 1, (int) ((gy + 0.5) * h / gh));
                for (int gx = 0; gx < gw; gx++) {
                    int px = Math.min(w - 1, (int) ((gx + 0.5) * w / gw));
                    boolean s = (img.getPixelRGBA(px, py) >>> 24) >= ALPHA_SOLID;
                    solid[gy * gw + gx] = s;
                    anyClear |= !s;
                }
            }
            if (!anyClear) return RECT;
            ExtrudeShape shape = trace(solid, gw, gh);
            if (shape != null) return shape;
            step *= 2; // za dużo krawędzi – rzadsza siatka
        }
    }

    private static boolean at(boolean[] solid, int gw, int gh, int x, int y) {
        return x >= 0 && y >= 0 && x < gw && y < gh && solid[y * gw + x];
    }

    /** null, gdy krawędzi jest więcej niż {@link #MAX_EDGES}. */
    private static ExtrudeShape trace(boolean[] solid, int gw, int gh) {
        float[] out = new float[256];
        int n = 0;
        // Krawędzie poziome: granica między wierszem r-1 a r.
        for (int r = 0; r <= gh; r++) {
            int c = 0;
            while (c < gw) {
                boolean up = at(solid, gw, gh, c, r - 1), down = at(solid, gw, gh, c, r);
                if (up == down) {
                    c++;
                    continue;
                }
                int start = c;
                while (c < gw && at(solid, gw, gh, c, r - 1) == up && at(solid, gw, gh, c, r) == down) c++;
                if (n >= MAX_EDGES) return null;
                if (out.length < (n + 1) * 8) out = java.util.Arrays.copyOf(out, out.length * 2);
                float v = (float) r / gh;
                float vIn = ((up ? r - 1 : r) + 0.5f) / gh;
                float u0 = (float) start / gw, u1 = (float) c / gw;
                int o = n * 8;
                out[o] = u0; out[o + 1] = v; out[o + 2] = u1; out[o + 3] = v;
                out[o + 4] = u0; out[o + 5] = vIn; out[o + 6] = u1; out[o + 7] = vIn;
                n++;
            }
        }
        // Krawędzie pionowe: granica między kolumną c-1 a c.
        for (int c = 0; c <= gw; c++) {
            int r = 0;
            while (r < gh) {
                boolean left = at(solid, gw, gh, c - 1, r), right = at(solid, gw, gh, c, r);
                if (left == right) {
                    r++;
                    continue;
                }
                int start = r;
                while (r < gh && at(solid, gw, gh, c - 1, r) == left && at(solid, gw, gh, c, r) == right) r++;
                if (n >= MAX_EDGES) return null;
                if (out.length < (n + 1) * 8) out = java.util.Arrays.copyOf(out, out.length * 2);
                float u = (float) c / gw;
                float uIn = ((left ? c - 1 : c) + 0.5f) / gw;
                float v0 = (float) start / gh, v1 = (float) r / gh;
                int o = n * 8;
                out[o] = u; out[o + 1] = v0; out[o + 2] = u; out[o + 3] = v1;
                out[o + 4] = uIn; out[o + 5] = v0; out[o + 6] = uIn; out[o + 7] = v1;
                n++;
            }
        }
        return new ExtrudeShape(java.util.Arrays.copyOf(out, n * 8), n);
    }
}
