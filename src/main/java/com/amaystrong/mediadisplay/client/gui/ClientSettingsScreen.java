package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.common.ForgeConfigSpec;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Ustawienia klienta w grze: zajęte miejsce i liczba plików w cache, limit cache, automatyczne pobieranie,
 * wskaźnik pobierania, pamięć na GIF, skala okien moda i ręczne czyszczenie cache. Otwierane z biblioteki i z listy modów.
 * Zmiany trafiają od razu do config/mediadisplay-client.toml.
 */
public class ClientSettingsScreen extends Screen {
    private static final int C_WINDOW = 0xF2161A21;
    private static final int C_BORDER = 0xFF2E3440;
    private static final int C_TEXT = 0xFFE6EAF0;
    private static final int C_MUTED = 0xFF8E98A6;
    private static final int C_HEADER = 0xFFB8C2CF;

    private static final int[] CACHE_LIMITS_MB = {512, 1024, 2048, 5120, 10240, -1};
    private static final int[] GIF_MEMORY_MB = {64, 128, 256, 512, 1024};
    private static final long CONFIRM_MS = 4_000;
    private static final int ROW = 18;
    private static final int BUTTON_W = 120;

    @Nullable
    private final Screen parent;
    private boolean returning;
    private int winX, winY, winW, winH;
    private long statsAt;
    private long cacheBytes;
    private int cacheFiles;
    private long confirmUntil;
    @Nullable
    private Component notice;

    public ClientSettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("gui.mediadisplay.settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        UiScale.apply(this);
        winW = Math.min(width - 12, 400);
        winH = Math.min(height - 10, 22 + ROW * 8 + 48); // pod wierszami miejsce na 3 linie opisu
        winX = (width - winW) / 2;
        winY = (height - winH) / 2;
        int bx = winX + winW - 8 - BUTTON_W;
        int y = winY + 22 + ROW; // pierwszy wiersz: stan cache (tekst)

        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, () -> Component.literal(cacheLimitLabel(cacheLimitMb())), this::cycleCacheLimit));
        y += ROW;
        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, () -> onOff(MediaDisplayConfig.autoDownload()),
                () -> toggle(MediaDisplayConfig.AUTO_DOWNLOAD), MediaDisplayConfig::autoDownload));
        y += ROW;
        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, () -> onOff(MediaDisplayConfig.showDownloadHud()),
                () -> toggle(MediaDisplayConfig.SHOW_DOWNLOAD_HUD), MediaDisplayConfig::showDownloadHud));
        y += ROW;
        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, () -> Component.literal(gifMemoryMb() + " MB"), this::cycleGifMemory));
        y += ROW;
        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, ClientSettingsScreen::uiScaleLabel, this::cycleUiScale));
        y += ROW;
        addRenderableWidget(new FlatButton(bx, y, BUTTON_W, 14, () -> Component.translatable(confirming()
                ? "gui.mediadisplay.settings.clear_confirm" : "gui.mediadisplay.settings.clear"), this::clearCache, this::confirming));

        int doneW = 80;
        addRenderableWidget(new FlatButton(winX + (winW - doneW) / 2, winY + winH - 22, doneW, 14,
                () -> Component.translatable("gui.done"), this::onClose));
        refreshStats(true);
    }

    // ================================================================== akcje

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "gui.mediadisplay.settings.on" : "gui.mediadisplay.settings.off");
    }

    private static int cacheLimitMb() {
        return MediaDisplayConfig.CLIENT_SPEC.isLoaded() ? MediaDisplayConfig.CACHE_LIMIT_MB.get() : 2048;
    }

    private static int gifMemoryMb() {
        return MediaDisplayConfig.CLIENT_SPEC.isLoaded() ? MediaDisplayConfig.GIF_MEMORY_MB.get() : 128;
    }

    private static String cacheLimitLabel(int mb) {
        if (mb < 0) return Component.translatable("gui.mediadisplay.settings.unlimited").getString();
        if (mb < 1024) return mb + " MB";
        double gb = mb / 1024.0;
        return (gb == Math.rint(gb) ? String.valueOf((int) gb) : String.format(Locale.ROOT, "%.1f", gb)) + " GB";
    }

    private static int next(int[] values, int current) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) return values[(i + 1) % values.length];
        }
        // Wartość spoza listy (ręcznie wpisana w pliku) – następna większa, „bez limitu” na końcu.
        for (int v : values) {
            if (v > current) return v;
        }
        return values[0];
    }

    private static <T> void set(ForgeConfigSpec.ConfigValue<T> value, T v) {
        if (!MediaDisplayConfig.CLIENT_SPEC.isLoaded()) return;
        value.set(v);
        value.save();
    }

    private static void toggle(ForgeConfigSpec.BooleanValue value) {
        if (!MediaDisplayConfig.CLIENT_SPEC.isLoaded()) return;
        set(value, !value.get());
    }

    private void cycleCacheLimit() {
        int current = cacheLimitMb();
        int nextValue = current < 0 ? CACHE_LIMITS_MB[0] : next(CACHE_LIMITS_MB, current);
        set(MediaDisplayConfig.CACHE_LIMIT_MB, nextValue);
        DownloadManager.applyCacheLimit(); // mniejszy limit – od razu usuwamy najdawniej używane, niepotrzebne pliki
        refreshStats(true);
    }

    private void cycleGifMemory() {
        set(MediaDisplayConfig.GIF_MEMORY_MB, next(GIF_MEMORY_MB, gifMemoryMb()));
        notice = Component.translatable("gui.mediadisplay.settings.gif_memory_note");
    }

    private static Component uiScaleLabel() {
        int cfg = MediaDisplayConfig.uiScale();
        if (cfg <= 0) return Component.translatable("gui.mediadisplay.settings.ui_scale_auto", UiScale.autoScale());
        return Component.literal(cfg + "×");
    }

    /** Auto → 1 → 2 → … → największa możliwa → Auto; nowa skala od razu w tym oknie. */
    private void cycleUiScale() {
        int cfg = MediaDisplayConfig.uiScale();
        int max = Math.min(UiScale.MAX_SETTING, UiScale.maxScale());
        int nextValue = cfg <= 0 ? 1 : cfg >= max ? 0 : cfg + 1;
        set(MediaDisplayConfig.UI_SCALE, nextValue);
        if (minecraft != null) init(minecraft, width, height);
    }

    private boolean confirming() {
        return Util.getMillis() < confirmUntil;
    }

    private void clearCache() {
        if (!confirming()) {
            confirmUntil = Util.getMillis() + CONFIRM_MS;
            return;
        }
        confirmUntil = 0;
        long before = ClientCache.totalSize();
        ClientCache.clearAll();
        DownloadManager.reset(); // potrzebne pliki zostaną pobrane ponownie
        refreshStats(true);
        notice = Component.translatable("gui.mediadisplay.settings.cleared", mb(before));
    }

    private void refreshStats(boolean force) {
        long now = Util.getMillis();
        if (!force && now - statsAt < 1000) return;
        statsAt = now;
        cacheBytes = ClientCache.totalSize();
        cacheFiles = ClientCache.fileCount();
    }

    private static String mb(long bytes) {
        double mb = bytes / (1024.0 * 1024.0);
        return mb >= 1024 ? String.format(Locale.ROOT, "%.2f GB", mb / 1024.0) : String.format(Locale.ROOT, "%.1f MB", mb);
    }

    // ================================================================== cykl życia

    @Override
    public void tick() {
        super.tick();
        if (parent instanceof LibraryScreen lib) lib.tickFromSettings(); // biblioteka z edytora – edycja trwa
    }

    @Override
    public void onClose() {
        returning = true;
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        UiScale.restore();
        if (!returning && parent instanceof LibraryScreen lib) lib.settingsClosedExternally();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Druga linia etykiety, gdy tekst nie mieści się w dwóch: przycięta z „…”. */
    private FormattedCharSequence ellipsis(FormattedCharSequence line, int maxW) {
        StringBuilder sb = new StringBuilder();
        line.accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        return Component.literal(font.plainSubstrByWidth(sb.toString(), maxW - font.width("…")) + "…").getVisualOrderText();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        refreshStats(false);
        if (minecraft != null && minecraft.level == null) renderDirtBackground(g);
        g.fill(0, 0, width, height, 0x66000000);
        g.fill(winX - 1, winY - 1, winX + winW + 1, winY + winH + 1, C_BORDER);
        g.fill(winX, winY, winX + winW, winY + winH, C_WINDOW);
        g.drawString(font, title, winX + 6, winY + 5, C_TEXT, false);
        Component esc = Component.translatable("gui.mediadisplay.esc");
        g.drawString(font, esc, winX + winW - font.width(esc) - 6, winY + 5, C_MUTED, false);

        int x = winX + 8;
        int y = winY + 22;
        g.drawString(font, Component.translatable("gui.mediadisplay.settings.cache_used", mb(cacheBytes), cacheFiles), x, y + 3, C_TEXT, false);
        y += ROW;
        String[] labels = {"cache_limit", "auto_download", "download_hud", "gif_memory", "ui_scale", "clear_label"};
        int labelW = winW - 24 - BUTTON_W;
        for (String key : labels) {
            // Długa etykieta zawija się na dwie linie obok przycisku; nic nie wychodzi poza okno.
            List<FormattedCharSequence> lines = font.split(Component.translatable("gui.mediadisplay.settings." + key), labelW);
            if (lines.size() <= 1) {
                if (!lines.isEmpty()) g.drawString(font, lines.get(0), x, y + 3, C_HEADER, false);
            } else {
                g.drawString(font, lines.get(0), x, y - 2, C_HEADER, false);
                g.drawString(font, lines.size() > 2 ? ellipsis(lines.get(1), labelW) : lines.get(1), x, y + 7, C_HEADER, false);
            }
            y += ROW;
        }
        Component info = notice != null ? notice : Component.translatable("gui.mediadisplay.settings.clear_info");
        int infoBottom = winY + winH - 26; // nad przyciskiem „Gotowe”
        for (FormattedCharSequence line : font.split(info, winW - 16)) {
            if (y + 2 + 9 > infoBottom) break;
            g.drawString(font, line, x, y + 2, C_MUTED, false);
            y += 10;
        }

        super.render(g, mouseX, mouseY, partialTick);
    }
}
