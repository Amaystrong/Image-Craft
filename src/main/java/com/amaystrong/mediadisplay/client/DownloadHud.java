package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.Locale;

/** Niewielki wskaźnik pobierania w prawym górnym rogu; nie blokuje sterowania, znika po zakończeniu. */
public final class DownloadHud {
    private static final int WIDTH = 170;

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, screenWidth, screenHeight) -> render(g, screenWidth);

    private DownloadHud() {}

    private static void render(GuiGraphics g, int screenWidth) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !MediaDisplayConfig.showDownloadHud()) return;
        boolean diskFull = DownloadManager.diskFull();
        if (!DownloadManager.active() && !diskFull) return;

        Font font = mc.font;
        long total = Math.max(1, DownloadManager.sessionTotalBytes());
        long done = Math.min(total, DownloadManager.sessionDoneBytes());
        int percent = (int) (done * 100 / total);

        int x = screenWidth - WIDTH - 6;
        int y = 6;
        g.fill(x - 4, y - 4, x + WIDTH + 2, y + 30, 0x90000000);

        Component title;
        if (diskFull) {
            title = Component.translatable("hud.mediadisplay.disk_full");
        } else if (DownloadManager.paused()) {
            title = Component.translatable("hud.mediadisplay.paused", percent);
        } else {
            title = Component.translatable("hud.mediadisplay.downloading", percent);
        }
        g.drawString(font, title, x, y, diskFull ? 0xFF6060 : 0xFFFFFF, false);

        int barY = y + 11;
        g.fill(x, barY, x + WIDTH, barY + 3, 0xFF303540);
        g.fill(x, barY, x + (int) (WIDTH * (done / (double) total)), barY + 3, 0xFF5BC8F5);

        String details = String.format(Locale.ROOT, "%d/%d • %s/%s • %s/s",
                DownloadManager.sessionDoneFiles(), DownloadManager.sessionTotalFiles(),
                mb(done), mb(total), mb(DownloadManager.bytesPerSecond()));
        g.drawString(font, details, x, barY + 6, 0xBBBBBB, false);
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
