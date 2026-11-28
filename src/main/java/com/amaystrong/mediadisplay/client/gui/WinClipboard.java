package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import net.minecraft.Util;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Pliki skopiowane w Eksploratorze Windows (CTRL+C) – format schowka CF_HDROP, odczytywany przez JNA
 * (dołączone do Minecrafta). Działa niezależnie od AWT. Na innych systemach zwraca pustą listę.
 */
public final class WinClipboard {
    private static final int CF_HDROP = 15;

    public interface User32Clip extends StdCallLibrary {
        boolean IsClipboardFormatAvailable(int format);

        boolean OpenClipboard(Pointer owner);

        boolean CloseClipboard();

        Pointer GetClipboardData(int format);
    }

    public interface Shell32Drop extends StdCallLibrary {
        int DragQueryFileW(Pointer drop, int index, char[] buffer, int size);
    }

    private static User32Clip user32;
    private static Shell32Drop shell32;
    private static boolean unavailable;

    private WinClipboard() {}

    static List<Path> files() {
        if (unavailable || Util.getPlatform() != Util.OS.WINDOWS) return List.of();
        try {
            if (user32 == null) {
                user32 = Native.load("user32", User32Clip.class);
                shell32 = Native.load("shell32", Shell32Drop.class);
            }
            if (!user32.IsClipboardFormatAvailable(CF_HDROP)) return List.of();
            boolean open = user32.OpenClipboard(null);
            for (int i = 0; i < 4 && !open; i++) { // schowek chwilowo zajęty przez inny program
                Thread.sleep(15);
                open = user32.OpenClipboard(null);
            }
            if (!open) return List.of();
            try {
                Pointer drop = user32.GetClipboardData(CF_HDROP);
                if (drop == null) return List.of();
                int count = shell32.DragQueryFileW(drop, -1, null, 0);
                List<Path> out = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    int len = shell32.DragQueryFileW(drop, i, null, 0);
                    if (len <= 0) continue;
                    char[] buf = new char[len + 1];
                    int got = shell32.DragQueryFileW(drop, i, buf, buf.length);
                    if (got <= 0) continue;
                    try {
                        out.add(Path.of(new String(buf, 0, got)));
                    } catch (Exception ignored) {
                        // nieprawidłowa ścieżka – pomijamy
                    }
                }
                return out;
            } finally {
                user32.CloseClipboard();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Throwable t) {
            unavailable = true;
            MediaDisplay.LOGGER.warn("Schowek plikow Windows niedostepny: {}", t.toString());
            return List.of();
        }
    }
}
