package com.amaystrong.mediadisplay.client.texture;

import net.minecraft.client.Minecraft;

/**
 * Wspólny zegar animacji: czas gry świata (synchronizowany z serwerem) z płynnym przejściem między tickami.
 * Każdy gracz, także dołączający później, liczy z niego tę samą fazę GIF-a.
 */
public final class AnimClock {
    private AnimClock() {}

    public static double gameTicks() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return 0;
        float partial = mc.isPaused() ? 0f : mc.getFrameTime();
        return mc.level.getGameTime() + partial;
    }
}
