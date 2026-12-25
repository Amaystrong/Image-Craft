package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Pasek slajdów w kolejności wyświetlania: klik wybiera slajd, kółko myszy przewija. */
public class SlideStrip extends AbstractWidget {
    public static final int CELL = 26;
    private static final int GAP = 3;

    private final Supplier<List<String>> slides;
    private final IntSupplier selected;
    private final IntConsumer onSelect;
    private int first;
    private int lastSelected = -1;

    public SlideStrip(int x, int y, int width, Supplier<List<String>> slides, IntSupplier selected, IntConsumer onSelect) {
        super(x, y, width, CELL + 8, Component.translatable("gui.mediadisplay.tab.slides"));
        this.slides = slides;
        this.selected = selected;
        this.onSelect = onSelect;
    }

    private int visibleCells() {
        return Math.max(1, (getWidth() - 4 + GAP) / (CELL + GAP));
    }

    private int indexAt(double mouseX, double mouseY, int count) {
        if (!isMouseOver(mouseX, mouseY)) return -1;
        int cell = (int) Math.floor((mouseX - getX() - 2) / (CELL + GAP));
        int index = cell + first;
        return cell >= 0 && cell < visibleCells() && index < count ? index : -1;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        List<String> ids = slides.get();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        int cells = visibleCells(), sel = selected.getAsInt();
        if (sel != lastSelected) { // nowo wybrany slajd zawsze widoczny
            lastSelected = sel;
            first = Mth.clamp(first, sel - cells + 1, Math.max(0, sel));
        }
        int maxFirst = Math.max(0, ids.size() - cells);
        first = Mth.clamp(first, 0, maxFirst);
        g.fill(x, y, x + w, y + h, 0xFF13161C);
        if (ids.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("gui.mediadisplay.slides.empty"), x + w / 2, y + h / 2 - 4, 0xFF8E98A6);
            return;
        }
        int hover = indexAt(mouseX, mouseY, ids.size());
        for (int i = 0; i < cells && first + i < ids.size(); i++) {
            int index = first + i;
            int cx = x + 2 + i * (CELL + GAP), cy = y + 2;
            g.fill(cx - 1, cy - 1, cx + CELL + 1, cy + CELL + 1, index == sel ? 0xFF4CAF50 : index == hover ? 0xFFE6EAF0 : 0xFF2E3440);
            g.fill(cx, cy, cx + CELL, cy + CELL, 0xFF0D0F13);
            MediaEntry e = ClientCatalog.get(ids.get(index));
            if (e != null) LibraryGrid.drawThumb(g, font, e, cx + 1, cy + 1, CELL - 2, CELL - 2);
            g.drawString(font, String.valueOf(index + 1), cx + 2, cy + 2, 0xFFFFFFFF, true);
        }
        if (maxFirst > 0) {
            int barW = Math.max(8, w * cells / ids.size());
            int barX = x + (w - barW) * first / maxFirst;
            g.fill(x, y + h - 2, x + w, y + h, 0xFF1E222A);
            g.fill(barX, y + h - 2, barX + barW, y + h, 0xFF5B6576);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        int index = indexAt(mouseX, mouseY, slides.get().size());
        if (index >= 0) onSelect.accept(index);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!isMouseOver(mouseX, mouseY)) return false;
        first = Mth.clamp(first - (int) Math.signum(delta), 0, Math.max(0, slides.get().size() - visibleCells()));
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, getMessage());
    }
}
