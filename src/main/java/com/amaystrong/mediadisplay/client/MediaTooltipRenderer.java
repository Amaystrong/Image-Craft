package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.item.MediaTooltip;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Powiększony podgląd w dymku Media Item: pełny obraz (GIF animowany), dopóki się wczytuje – miniatura,
 * a gdy pliku jeszcze nie ma – informacja o pobieraniu. Pod obrazem nazwa pliku, przycięta do szerokości obrazu.
 */
public class MediaTooltipRenderer implements ClientTooltipComponent {
    private static final int MAX_W = 128;
    private static final int MAX_H = 96;

    private static final int NAME_H = 10;

    private final String mediaId;
    private final int w;
    private final int h;
    private final String name;

    public MediaTooltipRenderer(MediaTooltip data) {
        this.mediaId = data.mediaId();
        MediaEntry e = ClientCatalog.get(mediaId);
        float aspect = e != null && e.width() > 0 && e.height() > 0 ? (float) e.width() / e.height() : 1f;
        int width = MAX_W;
        int height = Math.round(width / aspect);
        if (height > MAX_H) {
            height = MAX_H;
            width = Math.round(height * aspect);
        }
        this.w = Math.max(16, width);
        this.h = Math.max(16, height);
        this.name = e != null ? e.name() : "";
    }

    @Override
    public int getHeight() {
        return h + 4 + (name.isEmpty() ? 0 : NAME_H);
    }

    /** Tekst nie wychodzi poza obraz: za długa nazwa kończy się „…”. */
    private static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        String dots = "…";
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width(dots))) + dots;
    }

    @Override
    public int getWidth(Font font) {
        return w;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics g) {
        int top = y + 2;
        if (!name.isEmpty()) g.drawString(font, fit(font, name, w), x, top + h + 3, 0xFFAAAAAA, true);
        g.fill(x - 1, top - 1, x + w + 1, top + h + 1, 0xFF2E3440);
        g.fill(x, top, x + w, top + h, 0xFF0E1014);
        ResourceLocation tex = MediaTextureManager.preview(mediaId);
        if (tex == null) tex = MediaTextureManager.getThumbnail(mediaId);
        if (tex == null) {
            Component wait = Component.translatable("tooltip.mediadisplay.preview_loading");
            String s = font.plainSubstrByWidth(wait.getString(), w - 4);
            g.drawString(font, s, x + (w - font.width(s)) / 2, top + (h - 8) / 2, 0xFF8E98A6, false);
            return;
        }
        RenderSystem.enableBlend();
        g.blit(tex, x, top, w, h, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.disableBlend();
    }
}
