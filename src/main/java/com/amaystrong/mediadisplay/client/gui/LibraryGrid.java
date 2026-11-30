package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Siatka miniatur biblioteki serwera do szybkiego wyboru materiału w zakładce Multimedia. */
public class LibraryGrid extends AbstractWidget {
    private static final int CELL = 30;
    private static final int GAP = 3;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Supplier<String> selected;
    private final Consumer<MediaEntry> onPick;
    private List<MediaEntry> entries = new ArrayList<>();
    private int revision = -1;
    private int scrollRow;

    public LibraryGrid(int x, int y, int width, int height, Supplier<String> selected, Consumer<MediaEntry> onPick) {
        super(x, y, width, height, Component.translatable("gui.mediadisplay.library_header", 0));
        this.selected = selected;
        this.onPick = onPick;
    }

    private void refresh() {
        if (revision == ClientCatalog.revision()) return;
        revision = ClientCatalog.revision();
        entries = ClientCatalog.all();
        entries.sort(Comparator.comparingLong(MediaEntry::importedAt).reversed().thenComparing(MediaEntry::name));
        scrollRow = Mth.clamp(scrollRow, 0, maxScroll());
    }

    public int count() {
        refresh();
        return entries.size();
    }

    private int columns() {
        return Math.max(1, (getWidth() - 4 + GAP) / (CELL + GAP));
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - 4 + GAP) / (CELL + GAP));
    }

    private int maxScroll() {
        int rows = (entries.size() + columns() - 1) / columns();
        return Math.max(0, rows - visibleRows());
    }

    @Nullable
    private MediaEntry entryAt(double mouseX, double mouseY) {
        int cols = columns();
        int cx = (int) Math.floor((mouseX - getX() - 2) / (CELL + GAP));
        int cy = (int) Math.floor((mouseY - getY() - 2) / (CELL + GAP));
        if (cx < 0 || cx >= cols || cy < 0 || cy >= visibleRows()) return null;
        int index = (cy + scrollRow) * cols + cx;
        return index >= 0 && index < entries.size() ? entries.get(index) : null;
    }

    /** Materiał pod kursorem (np. dla menu PPM) albo null. */
    @Nullable
    public MediaEntry entryUnder(double mouseX, double mouseY) {
        if (!visible || !isMouseOver(mouseX, mouseY)) return null;
        refresh();
        return entryAt(mouseX, mouseY);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        refresh();
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        g.fill(x, y, x + w, y + h, 0xFF13161C);
        if (entries.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("gui.mediadisplay.library_empty"), x + w / 2, y + h / 2 - 4, 0xFF8E98A6);
            return;
        }
        int cols = columns();
        int rows = visibleRows();
        String sel = selected.get();
        MediaEntry hover = isHovered() ? entryAt(mouseX, mouseY) : null;
        g.enableScissor(x, y, x + w, y + h);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int index = (r + scrollRow) * cols + c;
                if (index >= entries.size()) break;
                MediaEntry e = entries.get(index);
                int cx = x + 2 + c * (CELL + GAP);
                int cy = y + 2 + r * (CELL + GAP);
                boolean isSel = e.id().equals(sel);
                int border = isSel ? 0xFF4CAF50 : e == hover ? 0xFFE6EAF0 : 0xFF2E3440;
                g.fill(cx - 1, cy - 1, cx + CELL + 1, cy + CELL + 1, border);
                g.fill(cx, cy, cx + CELL, cy + CELL, 0xFF0D0F13);
                drawThumb(g, font, e, cx + 1, cy + 1, CELL - 2, CELL - 2);
                if (e.format().animated()) {
                    g.drawString(font, "GIF", cx + CELL - font.width("GIF") - 1, cy + CELL - 9, 0xFFFFD54F, true);
                }
            }
        }
        g.disableScissor();
        int maxScroll = maxScroll();
        if (maxScroll > 0) { // pasek przewijania
            int barH = Math.max(8, h * rows / (rows + maxScroll));
            int barY = y + (h - barH) * scrollRow / maxScroll;
            g.fill(x + w - 2, y, x + w, y + h, 0xFF1E222A);
            g.fill(x + w - 2, barY, x + w, barY + barH, 0xFF5B6576);
        }
    }

    private static void drawThumb(GuiGraphics g, Font font, MediaEntry e, int x, int y, int w, int h) {
        ResourceLocation tex = MediaTextureManager.getThumbnail(e.id());
        if (tex == null) {
            String s = e.format().displayName;
            g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2, 0xFF5B6576, false);
            return;
        }
        float aspect = (float) e.width() / Math.max(1, e.height());
        int dw = w, dh = h;
        if (aspect >= 1f) dh = Math.max(1, Math.round(w / aspect));
        else dw = Math.max(1, Math.round(h * aspect));
        RenderSystem.enableBlend();
        g.blit(tex, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    /** Dymek z nazwą i parametrami materiału pod kursorem (rysowany na końcu klatki przez ekran). */
    @Nullable
    public List<Component> tooltipAt(int mouseX, int mouseY) {
        if (!visible || !isMouseOver(mouseX, mouseY)) return null;
        MediaEntry e = entryAt(mouseX, mouseY);
        if (e == null) return null;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(e.name()));
        lines.add(Component.translatable("gui.mediadisplay.media_info", e.format().displayName, e.resolution(),
                MediaEditorScreen.formatSize(e.size())).withStyle(s -> s.withColor(0xA0A8B4)));
        lines.add(Component.translatable("gui.mediadisplay.author", e.authorName(),
                Instant.ofEpochMilli(e.importedAt()).atZone(ZoneId.systemDefault()).format(DATE_FMT)).withStyle(s -> s.withColor(0x7A8494)));
        return lines;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        MediaEntry e = entryAt(mouseX, mouseY);
        if (e != null) onPick.accept(e);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!isMouseOver(mouseX, mouseY)) return false;
        scrollRow = Mth.clamp(scrollRow - (int) Math.signum(delta), 0, maxScroll());
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.translatable("gui.mediadisplay.library_header", entries.size()));
    }
}
