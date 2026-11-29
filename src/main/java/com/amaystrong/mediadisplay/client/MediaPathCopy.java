package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import com.amaystrong.mediadisplay.client.gui.StatusLine;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * „Kopiuj ścieżkę” z menu PPM w bibliotece: bezwzględna ścieżka pliku materiału trafia do schowka, żeby użyć go
 * w innym modzie. Bez kopiowania pliku – to ten sam plik, który wyświetla MediaDisplay (na serwerze z cache,
 * w świecie jednoosobowym z folderu świata). Gdy pliku jeszcze nie ma, najpierw jest pobierany.
 * Skopiowany plik nie jest usuwany automatycznie przy limicie cache – znika tylko przy ręcznym czyszczeniu
 * albo gdy materiał zostanie usunięty z biblioteki serwera.
 */
public final class MediaPathCopy {
    /** Po tym czasie oczekiwanie na pobranie jest porzucane. */
    private static final long TIMEOUT_MS = 10 * 60_000L;

    @Nullable
    private static String pendingId;
    private static long pendingSince;

    private MediaPathCopy() {}

    public static void copy(MediaEntry e) {
        Path p = ClientCache.resolve(e);
        if (p != null) {
            pendingId = null;
            done(e, p);
            return;
        }
        if (ClientCache.isLocalWorld()) { // w świecie jednoosobowym plik powinien leżeć w folderze świata
            notify(Component.translatable("message.mediadisplay.path_failed", e.name()), StatusLine.C_ERROR);
            return;
        }
        pendingId = e.id();
        pendingSince = Util.getMillis();
        DownloadManager.request(e.id());
        notify(Component.translatable("message.mediadisplay.path_downloading", e.name()), StatusLine.C_OK);
    }

    /** Co tick klienta: po pobraniu oczekującego pliku kopiuje jego ścieżkę. */
    public static void tick() {
        if (pendingId == null) return;
        MediaEntry e = ClientCatalog.get(pendingId);
        if (e == null) { // usunięty z biblioteki w trakcie
            pendingId = null;
            return;
        }
        Path p = ClientCache.resolve(e);
        if (p != null) {
            pendingId = null;
            done(e, p);
        } else if (Util.getMillis() - pendingSince > TIMEOUT_MS) {
            pendingId = null;
            notify(Component.translatable("message.mediadisplay.path_failed", e.name()), StatusLine.C_ERROR);
        }
    }

    public static void reset() {
        pendingId = null;
    }

    private static void done(MediaEntry e, Path p) {
        Minecraft.getInstance().keyboardHandler.setClipboard(p.toAbsolutePath().normalize().toString());
        ClientCache.pin(e.id());
        notify(Component.translatable("message.mediadisplay.path_copied", e.name()), StatusLine.C_OK);
    }

    /** Linia stanu w oknach moda; poza nimi – napis nad paskiem przedmiotów. */
    private static void notify(Component message, int color) {
        StatusLine.post(message, color);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && mc.player != null) mc.player.displayClientMessage(message, true);
    }
}
