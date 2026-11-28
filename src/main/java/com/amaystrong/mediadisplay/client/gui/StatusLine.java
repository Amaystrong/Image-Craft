package com.amaystrong.mediadisplay.client.gui;

import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;

/** Wspólna linia stanu okien MediaDisplay (edytor, biblioteka): import, przesyłanie, błędy. */
public final class StatusLine {
    public static final int C_ERROR = 0xFFFF6B6B;
    public static final int C_OK = 0xFF9BE39E;
    private static final long DURATION_MS = 6_000;

    @Nullable
    private static Component message;
    private static int color;
    private static long until;

    private StatusLine() {}

    /** Kolor z klucza tłumaczenia: error.* – czerwony, reszta – zielony. */
    public static void post(Component m) {
        boolean error = m.getContents() instanceof TranslatableContents tc && tc.getKey().startsWith("error.");
        post(m, error ? C_ERROR : C_OK);
    }

    public static void post(Component m, int c) {
        message = m;
        color = c;
        until = Util.getMillis() + DURATION_MS;
    }

    @Nullable
    public static Component current() {
        return message != null && Util.getMillis() < until ? message : null;
    }

    public static int color() {
        return color;
    }
}
