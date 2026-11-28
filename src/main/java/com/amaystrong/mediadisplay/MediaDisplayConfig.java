package com.amaystrong.mediadisplay;

import net.minecraftforge.common.ForgeConfigSpec;

/** Limity serwera. Plik: world/serverconfig/mediadisplay-server.toml */
public final class MediaDisplayConfig {
    public static final ForgeConfigSpec SERVER_SPEC;
    public static final ForgeConfigSpec.DoubleValue MAX_SCALE;
    public static final ForgeConfigSpec.DoubleValue MIN_SCALE;
    public static final ForgeConfigSpec.DoubleValue MAX_OFFSET;
    public static final ForgeConfigSpec.IntValue MAX_RENDER_RANGE;
    public static final ForgeConfigSpec.IntValue MAX_FILE_SIZE_MB;
    public static final ForgeConfigSpec.IntValue MAX_IMAGE_DIMENSION;
    public static final ForgeConfigSpec.IntValue MAX_GIF_FRAMES;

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
        MAX_IMAGE_DIMENSION = b.comment("Maksymalna szerokosc/wysokosc obrazu (px)").defineInRange("maxImageDimension", 4096, 64, 16384);
        MAX_GIF_FRAMES = b.comment("Maksymalna liczba klatek GIF").defineInRange("maxGifFrames", 500, 1, 5000);
        b.pop();
        SERVER_SPEC = b.build();
    }

    private MediaDisplayConfig() {}

    /** Bezpieczny odczyt (config serwera nie jest załadowany np. w menu głównym). */
    public static double maxScale() { return SERVER_SPEC.isLoaded() ? MAX_SCALE.get() : 64.0; }
    public static double minScale() { return SERVER_SPEC.isLoaded() ? MIN_SCALE.get() : 0.1; }
    public static double maxOffset() { return SERVER_SPEC.isLoaded() ? MAX_OFFSET.get() : 64.0; }
    public static int maxRenderRange() { return SERVER_SPEC.isLoaded() ? MAX_RENDER_RANGE.get() : 256; }
}
