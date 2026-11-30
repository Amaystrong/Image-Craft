package com.amaystrong.mediadisplay;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Limity serwera: world/serverconfig/mediadisplay-server.toml
 * Ustawienia klienta: config/mediadisplay-client.toml
 */
public final class MediaDisplayConfig {
    public static final ForgeConfigSpec SERVER_SPEC;
    public static final ForgeConfigSpec.DoubleValue MAX_SCALE;
    public static final ForgeConfigSpec.DoubleValue MIN_SCALE;
    public static final ForgeConfigSpec.DoubleValue MAX_OFFSET;
    public static final ForgeConfigSpec.IntValue MAX_RENDER_RANGE;
    public static final ForgeConfigSpec.IntValue MAX_FILE_SIZE_MB;
    public static final ForgeConfigSpec.IntValue MAX_IMAGE_DIMENSION;
    public static final ForgeConfigSpec.IntValue MAX_GIF_FRAMES;
    public static final ForgeConfigSpec.IntValue MAX_GIF_DECODED_MB;
    public static final ForgeConfigSpec.IntValue IMPORT_COOLDOWN_SECONDS;
    public static final ForgeConfigSpec.IntValue MAX_FILES_PER_IMPORT;
    public static final ForgeConfigSpec.IntValue SEND_KBPS_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue SEND_KBPS_TOTAL;

    public static final ForgeConfigSpec CLIENT_SPEC;
    public static final ForgeConfigSpec.IntValue CACHE_LIMIT_MB;
    public static final ForgeConfigSpec.BooleanValue AUTO_DOWNLOAD;
    public static final ForgeConfigSpec.BooleanValue SHOW_DOWNLOAD_HUD;
    public static final ForgeConfigSpec.IntValue GIF_MEMORY_MB;
    public static final ForgeConfigSpec.IntValue UI_SCALE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("transform");
        MIN_SCALE = b.comment("Minimalna skala obrazu (bloki na os)").defineInRange("minScale", 0.1, 0.01, 1.0);
        MAX_SCALE = b.comment("Maksymalna skala obrazu (bloki na os)").defineInRange("maxScale", 64.0, 1.0, 512.0);
        MAX_OFFSET = b.comment("Maksymalne przesuniecie od mocowania (bloki, w kazda strone)").defineInRange("maxOffset", 64.0, 0.0, 256.0);
        MAX_RENDER_RANGE = b.comment("Maksymalny zasieg renderowania (bloki)").defineInRange("maxRenderRange", 256, 1, 256);
        b.pop();
        b.push("media");
        MAX_FILE_SIZE_MB = b.comment("Maksymalny rozmiar importowanego pliku (MB)").defineInRange("maxFileSizeMb", 20, 1, 512);
        MAX_IMAGE_DIMENSION = b.comment("Maksymalna szerokosc/wysokosc obrazu (px); wiecej niz 8192 nie wyswietli sie u graczy").defineInRange("maxImageDimension", 4096, 64, 8192);
        MAX_GIF_FRAMES = b.comment("Maksymalna liczba klatek GIF").defineInRange("maxGifFrames", 500, 1, 5000);
        MAX_GIF_DECODED_MB = b.comment("Maksymalna pamiec GIF-a po zdekodowaniu (MB)").defineInRange("maxGifDecodedMb", 256, 16, 4096);
        IMPORT_COOLDOWN_SECONDS = b.comment("Minimalny odstep miedzy importami jednego gracza (s)").defineInRange("importCooldownSeconds", 3, 0, 600);
        MAX_FILES_PER_IMPORT = b.comment("Maksymalna liczba plikow w jednym imporcie wielu plikow (CTRL+V, wybor wielu plikow, przeciaganie)",
                "Odstep importCooldownSeconds obowiazuje miedzy takimi importami, a nie miedzy plikami jednego importu").defineInRange("maxFilesPerImport", 100, 1, 1000);
        b.pop();
        b.push("transfer");
        SEND_KBPS_PER_PLAYER = b.comment("Maksymalna predkosc wysylania plikow do jednego gracza (KB/s)").defineInRange("sendKBpsPerPlayer", 2048, 16, 1_000_000);
        SEND_KBPS_TOTAL = b.comment("Maksymalna laczna predkosc wysylania plikow do wszystkich graczy (KB/s)").defineInRange("sendKBpsTotal", 8192, 16, 10_000_000);
        b.pop();
        SERVER_SPEC = b.build();

        ForgeConfigSpec.Builder c = new ForgeConfigSpec.Builder();
        c.push("cache");
        CACHE_LIMIT_MB = c.comment("Limit lokalnego cache w MB (512, 1024, 2048, 5120, 10240; -1 = bez limitu)").defineInRange("cacheLimitMb", 2048, -1, 1_000_000);
        AUTO_DOWNLOAD = c.comment("Pobieraj cala biblioteke w tle po wejsciu na serwer (false = tylko potrzebne pliki)").define("autoDownload", true);
        SHOW_DOWNLOAD_HUD = c.comment("Pokazuj wskaznik pobierania w prawym gornym rogu").define("showDownloadHud", true);
        c.pop();
        c.push("animation");
        GIF_MEMORY_MB = c.comment("Maksymalna pamiec karty graficznej na jeden GIF (MB); wieksze animacje sa zmniejszane").defineInRange("gifMemoryMb", 128, 16, 2048);
        c.pop();
        c.push("gui");
        UI_SCALE = c.comment("Skala okien moda, niezalezna od skali GUI gry (0 = automatycznie wg rozdzielczosci, 1-6 = stala)").defineInRange("uiScale", 0, 0, 6);
        c.pop();
        CLIENT_SPEC = c.build();
    }

    private MediaDisplayConfig() {}

    // Bezpieczne odczyty (config serwera nie jest załadowany np. w menu głównym).
    public static double maxScale() { return SERVER_SPEC.isLoaded() ? MAX_SCALE.get() : 64.0; }
    public static double minScale() { return SERVER_SPEC.isLoaded() ? MIN_SCALE.get() : 0.1; }
    public static double maxOffset() { return SERVER_SPEC.isLoaded() ? MAX_OFFSET.get() : 64.0; }
    public static int maxRenderRange() { return SERVER_SPEC.isLoaded() ? MAX_RENDER_RANGE.get() : 256; }
    public static long maxFileSizeBytes() { return (SERVER_SPEC.isLoaded() ? MAX_FILE_SIZE_MB.get() : 20) * 1024L * 1024L; }
    public static int maxImageDimension() { return SERVER_SPEC.isLoaded() ? MAX_IMAGE_DIMENSION.get() : 4096; }
    public static int maxGifFrames() { return SERVER_SPEC.isLoaded() ? MAX_GIF_FRAMES.get() : 500; }
    public static long maxGifDecodedBytes() { return (SERVER_SPEC.isLoaded() ? MAX_GIF_DECODED_MB.get() : 256) * 1024L * 1024L; }
    public static int importCooldownSeconds() { return SERVER_SPEC.isLoaded() ? IMPORT_COOLDOWN_SECONDS.get() : 3; }
    public static int maxFilesPerImport() { return SERVER_SPEC.isLoaded() ? MAX_FILES_PER_IMPORT.get() : 100; }
    public static long sendBytesPerTickPerPlayer() { return (SERVER_SPEC.isLoaded() ? SEND_KBPS_PER_PLAYER.get() : 2048) * 1024L / 20L; }
    public static long sendBytesPerTickTotal() { return (SERVER_SPEC.isLoaded() ? SEND_KBPS_TOTAL.get() : 8192) * 1024L / 20L; }

    public static long cacheLimitBytes() {
        int mb = CLIENT_SPEC.isLoaded() ? CACHE_LIMIT_MB.get() : 2048;
        return mb < 0 ? Long.MAX_VALUE : mb * 1024L * 1024L;
    }
    public static boolean autoDownload() { return !CLIENT_SPEC.isLoaded() || AUTO_DOWNLOAD.get(); }
    public static boolean showDownloadHud() { return !CLIENT_SPEC.isLoaded() || SHOW_DOWNLOAD_HUD.get(); }
    public static int uiScale() { return CLIENT_SPEC.isLoaded() ? UI_SCALE.get() : 0; }
    public static long gifMemoryBytes() { return (CLIENT_SPEC.isLoaded() ? GIF_MEMORY_MB.get() : 128) * 1024L * 1024L; }
}
