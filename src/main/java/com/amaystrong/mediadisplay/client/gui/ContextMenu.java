package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.MediaPathCopy;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Małe menu kontekstowe (PPM) rysowane nad ekranem: lista poleceń; kliknięcie obok albo ESC je zamyka. */
public final class ContextMenu {
    private static final int ROW = 13;
    private static final int PAD = 2;

    private record Entry(Component label, Runnable action) {}

    private final List<Entry> entries = new ArrayList<>();
    private int x, y, w, h;

    /** Menu dla materiału z biblioteki (miniatura w edytorze albo w oknie biblioteki). */
    public static ContextMenu forMedia(MediaEntry e) {
        ContextMenu menu = new ContextMenu().add(Component.translatable("gui.mediadisplay.menu.copy_path"), () -> MediaPathCopy.copyPath(e));
        if (MediaPathCopy.bbsAvailable()) {
            menu.add(Component.translatable("gui.mediadisplay.menu.copy_bbs"), () -> MediaPathCopy.copyBbsLink(e));
        }
        return menu;
    }

    public ContextMenu add(Component label, Runnable action) {
        entries.add(new Entry(label, action));
        return this;
    }

    /** Ustawia menu przy kursorze, tak żeby w całości mieściło się na ekranie. */
    public ContextMenu openAt(int mouseX, int mouseY, int screenW, int screenH) {
        Font font = Minecraft.getInstance().font;
        int maxW = 0;
        for (Entry e : entries) maxW = Math.max(maxW, font.width(e.label()));
        w = maxW + 12;
        h = entries.size() * ROW + PAD * 2;
        x = Math.max(2, Math.min(mouseX, screenW - w - 2));
        y = Math.max(2, Math.min(mouseY, screenH - h - 2));
        return this;
    }

    private int indexAt(double mx, double my) {
        if (mx < x || mx >= x + w || my < y + PAD || my >= y + h - PAD) return -1;
        int i = (int) ((my - y - PAD) / ROW);
        return i >= 0 && i < entries.size() ? i : -1;
    }

    public boolean isMouseOver(double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public void render(GuiGraphics g, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 500f); // nad dymkami i podglądami
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF4A5363);
        g.fill(x, y, x + w, y + h, 0xF0181C22);
        int hover = indexAt(mouseX, mouseY);
        for (int i = 0; i < entries.size(); i++) {
            int ry = y + PAD + i * ROW;
            if (i == hover) g.fill(x + 1, ry, x + w - 1, ry + ROW, 0xFF2C3A4A);
            g.drawString(font, entries.get(i).label(), x + 6, ry + 3, 0xFFE6EAF0, false);
        }
        g.pose().popPose();
    }

    /** @return true, gdy kliknięto polecenie (zostało wykonane) */
    public boolean click(double mx, double my) {
        int i = indexAt(mx, my);
        if (i < 0) return false;
        entries.get(i).action().run();
        return true;
    }
}
