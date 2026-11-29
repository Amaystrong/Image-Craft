package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Osie X/Y/Z w podglądzie edytora rysowane na wierzchu (bez testu głębi – widać je także w ziemi):
 * od punktu zakotwiczenia, z literą w małej ramce na końcu. Oś pola pod kursorem jest grubsza, dłuższa i jaśniejsza.
 * W widoku „Świat” punkty są rzutowane w trakcie rysowania świata, a rysowane w oknie edytora.
 */
public final class AxisOverlay {
    private static final String[] LETTERS = {"X", "Y", "Z"};
    private static final int[] COLORS = {0xFFFF5A5A, 0xFF5AD25A, 0xFF5A9BFF};

    /** Rzut z ostatniej klatki świata: [0] punkt zakotwiczenia, [1..3] końce osi X/Y/Z – współrzędne NDC. */
    private static final float[][] NDC = new float[4][2];
    private static final boolean[] VISIBLE = new boolean[4];
    private static int activeSlot = -1;
    private static boolean captured;

    private AxisOverlay() {}

    /** Długość osi widocznej cały czas. */
    public static float idleLength(MediaConfig c) {
        return EditorMath.AxisKind.OFFSET_X.halfLength(c) * 0.45f;
    }

    /** Kierunki i długości osi: oś pola pod kursorem zastępuje swoją krótką osią tego samego koloru. */
    public static Vector3f[] tips(MediaConfig c, Vector3f anchor, @Nullable EditorMath.AxisKind active) {
        Vector3f[] tips = new Vector3f[3];
        float idle = idleLength(c);
        for (EditorMath.AxisKind k : EditorMath.AxisKind.IDLE) {
            tips[k.slot()] = k.direction(c).mul(idle).add(anchor);
        }
        if (active != null) tips[active.slot()] = active.direction(c).mul(active.halfLength(c)).add(anchor);
        return tips;
    }

    // ------------------------------------------------------------------ widok „Świat”

    /** W trakcie rysowania świata: rzut punktów (względem kamery) na ekran. */
    public static void capture(Matrix4f projection, Matrix4f view, Vector3f anchorRel, Vector3f[] tipsRel,
                               @Nullable EditorMath.AxisKind active) {
        Matrix4f pv = new Matrix4f(projection).mul(view);
        project(pv, anchorRel, 0);
        for (int i = 0; i < 3; i++) project(pv, tipsRel[i], i + 1);
        activeSlot = active == null ? -1 : active.slot();
        captured = true;
    }

    private static void project(Matrix4f pv, Vector3f p, int i) {
        Vector4f q = pv.transform(new Vector4f(p.x, p.y, p.z, 1f));
        VISIBLE[i] = q.w > 0.01f;
        if (!VISIBLE[i]) return;
        NDC[i][0] = q.x / q.w;
        NDC[i][1] = q.y / q.w;
    }

    public static void invalidate() {
        captured = false;
    }

    /** Rysuje osie z ostatniego rzutu (w oknie edytora, przycięte do okienka podglądu). */
    public static void drawCaptured(GuiGraphics g, Font font, int screenW, int screenH) {
        if (!captured || !VISIBLE[0]) return;
        float ax = (NDC[0][0] + 1f) * 0.5f * screenW, ay = (1f - NDC[0][1]) * 0.5f * screenH;
        float[][] tips = new float[3][];
        for (int i = 0; i < 3; i++) {
            if (!VISIBLE[i + 1]) continue;
            tips[i] = new float[]{(NDC[i + 1][0] + 1f) * 0.5f * screenW, (1f - NDC[i + 1][1]) * 0.5f * screenH};
        }
        draw(g, font, ax, ay, tips, activeSlot);
    }

    // ------------------------------------------------------------------ rysowanie (oba widoki)

    /** @param tips końce osi w pikselach okna (null – oś za kamerą) */
    public static void draw(GuiGraphics g, Font font, float ax, float ay, float[][] tips, int active) {
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 300f);
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        // Najpierw zwykłe osie, wyróżniona na końcu – na wierzchu.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 3; i++) {
                if (tips[i] == null || (i == active) != (pass == 1)) continue;
                boolean hot = i == active;
                int color = hot ? brighter(COLORS[i]) : (COLORS[i] & 0x00FFFFFF) | 0xD0000000;
                line(vc, m, ax, ay, tips[i][0], tips[i][1], hot ? 3f : 1.5f, color);
            }
        }
        g.flush();
        for (int i = 0; i < 3; i++) {
            if (tips[i] == null) continue;
            float dx = tips[i][0] - ax, dy = tips[i][1] - ay;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            float lx = tips[i][0], ly = tips[i][1];
            if (len > 0.5f) { // ramka tuż za końcem osi
                lx += dx / len * 7f;
                ly += dy / len * 7f;
            }
            int bx = Math.round(lx) - 5, by = Math.round(ly) - 6;
            boolean hot = i == active;
            g.fill(bx, by, bx + 11, by + 12, hot ? 0xE0303A30 : 0xB0202620);
            if (hot) {
                int c = brighter(COLORS[i]);
                g.fill(bx - 1, by - 1, bx + 12, by, c);
                g.fill(bx - 1, by + 12, bx + 12, by + 13, c);
                g.fill(bx - 1, by, bx, by + 12, c);
                g.fill(bx + 11, by, bx + 12, by + 12, c);
            }
            g.drawString(font, LETTERS[i], bx + 6 - font.width(LETTERS[i]) / 2, by + 2, hot ? brighter(COLORS[i]) : COLORS[i], false);
        }
        g.pose().popPose();
    }

    private static void line(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1, float thickness, int argb) {
        float dx = x1 - x0, dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-3f) return;
        float nx = -dy / len * thickness * 0.5f, ny = dx / len * thickness * 0.5f;
        vc.vertex(m, x0 + nx, y0 + ny, 0f).color(argb).endVertex();
        vc.vertex(m, x1 + nx, y1 + ny, 0f).color(argb).endVertex();
        vc.vertex(m, x1 - nx, y1 - ny, 0f).color(argb).endVertex();
        vc.vertex(m, x0 - nx, y0 - ny, 0f).color(argb).endVertex();
        // druga kolejność wierzchołków – widoczna niezależnie od kierunku osi (odrzucanie tylnych ścian)
        vc.vertex(m, x0 - nx, y0 - ny, 0f).color(argb).endVertex();
        vc.vertex(m, x1 - nx, y1 - ny, 0f).color(argb).endVertex();
        vc.vertex(m, x1 + nx, y1 + ny, 0f).color(argb).endVertex();
        vc.vertex(m, x0 + nx, y0 + ny, 0f).color(argb).endVertex();
    }

    private static int brighter(int argb) {
        int r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, b = argb & 0xFF;
        r += (255 - r) * 2 / 5;
        gr += (255 - gr) * 2 / 5;
        b += (255 - b) * 2 / 5;
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }
}
