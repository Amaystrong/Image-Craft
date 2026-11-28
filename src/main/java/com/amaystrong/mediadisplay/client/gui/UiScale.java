package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;

/**
 * Skala okien moda niezależna od skali GUI gry. Na czas otwarcia ekranu moda okno gry dostaje skalę moda
 * (myszka, rysowanie i układ liczą się w niej same), a po zamknięciu wraca skala z ustawień gry.
 * „Auto” dobiera skalę tak, żeby edytor zajmował mniej więcej połowę ekranu.
 */
public final class UiScale {
    /** Typowy rozmiar edytora w pikselach GUI. */
    private static final double REF_W = 440, REF_H = 256;
    public static final int MAX_SETTING = 6;

    private UiScale() {}

    /** Największa skala, przy której gra mieści swoje ekrany (jak „Auto” w opcjach gry). */
    public static int maxScale() {
        Minecraft mc = Minecraft.getInstance();
        return Math.max(1, mc.getWindow().calculateScale(0, mc.isEnforceUnicode()));
    }

    /** Skala automatyczna dla bieżącej rozdzielczości. */
    public static int autoScale() {
        Window win = Minecraft.getInstance().getWindow();
        int auto = (int) Math.floor(Math.min(win.getWidth() * 0.6 / REF_W, win.getHeight() * 0.75 / REF_H));
        return Mth.clamp(auto, 1, maxScale());
    }

    public static int target() {
        int cfg = MediaDisplayConfig.uiScale();
        return cfg > 0 ? Math.min(cfg, maxScale()) : autoScale();
    }

    /** Na początku init() ekranu moda: skala moda i rozmiar ekranu w tej skali. */
    public static void apply(Screen screen) {
        Window win = Minecraft.getInstance().getWindow();
        int s = target();
        if (win.getGuiScale() != s) win.setGuiScale(s);
        screen.width = win.getGuiScaledWidth();
        screen.height = win.getGuiScaledHeight();
    }

    /** Po zamknięciu ekranu moda: skala z ustawień gry. */
    public static void restore() {
        Minecraft mc = Minecraft.getInstance();
        Window win = mc.getWindow();
        int s = win.calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
        if (win.getGuiScale() != s) win.setGuiScale(s);
    }
}
