package com.amaystrong.mediadisplay.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * Próbnik koloru: kwadrat nasycenia i jasności (biel w lewym górnym rogu, czysty odcień w prawym górnym,
 * czerń na dole) i pionowy pasek odcienia z prawej. Przeciągnięcie myszą = jedna operacja historii.
 */
public class ColorPicker extends AbstractWidget {
    /** Szerokość paska odcienia i odstęp od kwadratu. */
    private static final int HUE_W = 10, GAP = 4;
    private static final int[] HUES = {0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0000FF, 0xFF00FF, 0xFF0000};

    public interface Listener {
        /** Aktualne HSV (0–1) edytowanego koloru. */
        float[] hsv();

        void begin();

        void set(float hue, float saturation, float brightness);

        void end();
    }

    private final Listener listener;
    /** 0 – nic, 1 – kwadrat, 2 – pasek odcienia. */
    private int dragPart;

    public ColorPicker(int x, int y, int w, int h, Listener listener) {
        super(x, y, w, h, Component.empty());
        this.listener = listener;
    }

    private int squareW() {
        return getWidth() - HUE_W - GAP;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = getX(), y = getY(), h = getHeight(), sw = squareW();
        float[] hsv = listener.hsv();
        int hueRgb = Mth.hsvToRgb(Mth.clamp(hsv[0], 0f, 0.9999f), 1f, 1f) & 0xFFFFFF;

        // Kwadrat: poziomo biel → odcień, na to pionowo przezroczystość → czerń.
        g.fill(x - 1, y - 1, x + sw + 1, y + h + 1, 0xFF3B4250);
        int iw = Math.max(1, sw);
        for (int i = 0; i < iw; i++) {
            g.fill(x + i, y, x + i + 1, y + h, 0xFF000000 | lerp(0xFFFFFF, hueRgb, iw == 1 ? 1f : i / (float) (iw - 1)));
        }
        g.fillGradient(x, y, x + sw, y + h, 0x00000000, 0xFF000000);

        // Pasek odcienia: czerwony u góry, przez żółty, zielony, …, z powrotem czerwony na dole.
        int hx = x + sw + GAP;
        g.fill(hx - 1, y - 1, hx + HUE_W + 1, y + h + 1, 0xFF3B4250);
        int seg = HUES.length - 1;
        for (int i = 0; i < seg; i++) {
            int y0 = y + Math.round(h * i / (float) seg), y1 = y + Math.round(h * (i + 1) / (float) seg);
            g.fillGradient(hx, y0, hx + HUE_W, y1, 0xFF000000 | HUES[i], 0xFF000000 | HUES[i + 1]);
        }

        // Znaczniki.
        int mx = x + Math.round(hsv[1] * (sw - 1));
        int my = y + Math.round((1f - hsv[2]) * (h - 1));
        int ring = hsv[2] > 0.55f && hsv[1] < 0.5f ? 0xFF000000 : 0xFFFFFFFF;
        g.fill(mx - 3, my - 3, mx + 4, my - 2, ring);
        g.fill(mx - 3, my + 3, mx + 4, my + 4, ring);
        g.fill(mx - 3, my - 2, mx - 2, my + 3, ring);
        g.fill(mx + 3, my - 2, mx + 4, my + 3, ring);
        int hy = y + Math.round(Mth.clamp(hsv[0], 0f, 1f) * (h - 1));
        g.fill(hx - 2, hy - 1, hx + HUE_W + 2, hy + 2, 0xFF000000);
        g.fill(hx - 1, hy, hx + HUE_W + 1, hy + 1, 0xFFFFFFFF);
    }

    private static int lerp(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int gg = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bb = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (r << 16) | (gg << 8) | bb;
    }

    public boolean isPicking() {
        return dragPart != 0;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        dragPart = mouseX < getX() + squareW() + GAP / 2.0 ? 1 : 2;
        listener.begin();
        pick(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (dragPart == 0) return false;
        pick(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return finish();
    }

    /** Koniec przeciągania (także gdy przycisk puszczono poza próbnikiem). */
    public boolean finish() {
        if (dragPart == 0) return false;
        dragPart = 0;
        listener.end();
        return true;
    }

    private void pick(double mouseX, double mouseY) {
        float[] hsv = listener.hsv();
        float fy = (float) Mth.clamp((mouseY - getY()) / Math.max(1, getHeight() - 1), 0, 1);
        if (dragPart == 1) {
            float fx = (float) Mth.clamp((mouseX - getX()) / Math.max(1, squareW() - 1), 0, 1);
            listener.set(hsv[0], fx, 1f - fy);
        } else {
            listener.set(Math.min(fy, 0.9999f), hsv[1], hsv[2]);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
    }
}
