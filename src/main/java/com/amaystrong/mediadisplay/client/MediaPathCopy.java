package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import com.amaystrong.mediadisplay.client.gui.StatusLine;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.util.MediaFiles;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Locale;

/**
 * Polecenia z menu PPM w bibliotece, które dają plik materiału innemu modowi. Bez kopiowania pliku – to ten sam plik,
 * który wyświetla MediaDisplay (na serwerze z cache, w świecie jednoosobowym z folderu świata). Gdy pliku jeszcze nie
 * ma, najpierw jest pobierany. Skopiowany plik nie jest usuwany automatycznie przy limicie cache.
 * <ul>
 * <li>„Kopiuj ścieżkę” – bezwzględna ścieżka pliku do schowka.</li>
 * <li>„Kopiuj link dla BBS” (tylko gdy mod BBS jest wczytany) – BBS czyta obrazy wyłącznie z linków
 * {@code assets:…} względem {@code config/bbs/assets}, więc w {@code textures/mediadisplay} powstaje link twardy
 * (ten sam plik na dysku pod drugą nazwą, bez zajmowania miejsca), a do schowka trafia link {@code assets:…}.
 * Plik jest tylko do odczytu, żeby edytor tekstur BBS nie nadpisał danych MediaDisplay.</li>
 * </ul>
 */
public final class MediaPathCopy {
    /** Po tym czasie oczekiwanie na pobranie jest porzucane. */
    private static final long TIMEOUT_MS = 10 * 60_000L;
    private static final String BBS_MOD_ID = "bbs";
    private static final String BBS_DIR = "textures/mediadisplay";

    @Nullable
    private static String pendingId;
    private static boolean pendingBbs;
    private static long pendingSince;
    @Nullable
    private static Boolean bbsLoaded;

    private MediaPathCopy() {}

    public static void copyPath(MediaEntry e) {
        start(e, false);
    }

    public static void copyBbsLink(MediaEntry e) {
        start(e, true);
    }

    /** Mod BBS (Fabric, w Forge przez Sinytra Connector) jest wczytany. */
    public static boolean bbsAvailable() {
        if (bbsLoaded == null) bbsLoaded = ModList.get().isLoaded(BBS_MOD_ID) || fabricModLoaded(BBS_MOD_ID);
        return bbsLoaded;
    }

    private static boolean fabricModLoaded(String id) {
        try {
            Class<?> loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object instance = loader.getMethod("getInstance").invoke(null);
            return (Boolean) loader.getMethod("isModLoaded", String.class).invoke(instance, id);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void start(MediaEntry e, boolean bbs) {
        Path p = ClientCache.resolve(e);
        if (p != null) {
            pendingId = null;
            done(e, p, bbs);
            return;
        }
        if (ClientCache.isLocalWorld()) { // w świecie jednoosobowym plik powinien leżeć w folderze świata
            notify(Component.translatable("message.mediadisplay.path_failed", e.name()), StatusLine.C_ERROR);
            return;
        }
        pendingId = e.id();
        pendingBbs = bbs;
        pendingSince = Util.getMillis();
        DownloadManager.request(e.id());
        notify(Component.translatable(bbs ? "message.mediadisplay.bbs_downloading" : "message.mediadisplay.path_downloading",
                e.name()), StatusLine.C_OK);
    }

    /** Co tick klienta: po pobraniu oczekującego pliku kończy kopiowanie. */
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
            done(e, p, pendingBbs);
        } else if (Util.getMillis() - pendingSince > TIMEOUT_MS) {
            pendingId = null;
            notify(Component.translatable("message.mediadisplay.path_failed", e.name()), StatusLine.C_ERROR);
        }
    }

    public static void reset() {
        pendingId = null;
    }

    private static void done(MediaEntry e, Path p, boolean bbs) {
        if (bbs) {
            doneBbs(e, p);
            return;
        }
        Minecraft.getInstance().keyboardHandler.setClipboard(p.toAbsolutePath().normalize().toString());
        ClientCache.pin(e.id());
        notify(Component.translatable("message.mediadisplay.path_copied", e.name()), StatusLine.C_OK);
    }

    private static void doneBbs(MediaEntry e, Path source) {
        if (!bbsAvailable()) return;
        String fileName = bbsFileName(e);
        Path dir = FMLPaths.GAMEDIR.get().resolve("config").resolve("bbs").resolve("assets").resolve(BBS_DIR);
        Path target = dir.resolve(fileName);
        try {
            Files.createDirectories(dir);
            // nazwa zawiera początek skrótu SHA-256, więc istniejący plik ma tę samą zawartość – zostaje
            if (!Files.isRegularFile(target)) createLink(target, source);
            MediaFiles.setReadOnly(target, true);
        } catch (IOException | UnsupportedOperationException | SecurityException ex) {
            MediaDisplay.LOGGER.warn("Nie udalo sie utworzyc linku twardego {} -> {}", target, source, ex);
            notify(Component.translatable("message.mediadisplay.bbs_failed", e.name()), StatusLine.C_ERROR);
            return;
        }
        // bez tego plik usunięty z cache przez limit i pobrany ponownie leżałby na dysku dwa razy
        ClientCache.pin(e.id());
        Minecraft.getInstance().keyboardHandler.setClipboard("assets:" + BBS_DIR + "/" + fileName);
        notify(Component.translatable("message.mediadisplay.bbs_copied", e.name()), StatusLine.C_OK);
    }

    private static void createLink(Path target, Path source) throws IOException {
        try {
            Files.createLink(target, source);
        } catch (AccessDeniedException ex) { // plik jest już tylko do odczytu (link BBS pod inną nazwą)
            MediaFiles.setReadOnly(source, false);
            Files.createLink(target, source);
        }
    }

    /**
     * Czytelna nazwa bez polskich znaków i spacji + 8 znaków skrótu, np. {@code zachod_slonca_69c50ef4.png}.
     * Zawsze {@code .png}: przeglądarka plików BBS pokazuje tylko pliki .png, a BBS rozpoznaje format po zawartości
     * (JPG działa normalnie, z GIF-a pokazuje pierwszą klatkę).
     */
    static String bbsFileName(MediaEntry e) {
        String base = e.name();
        int dot = base.lastIndexOf('.');
        if (dot > 0 && base.length() - dot <= 5) base = base.substring(0, dot);
        String ascii = Normalizer.normalize(base.replace('ł', 'l').replace('Ł', 'L'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        String clean = ascii.replaceAll("[^a-z0-9_-]+", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
        if (clean.length() > 40) clean = clean.substring(0, 40).replaceAll("_$", "");
        if (clean.isEmpty()) clean = "obraz";
        String hash = e.id().length() > 8 ? e.id().substring(0, 8) : e.id();
        return clean + "_" + hash + ".png";
    }

    /** Linia stanu w oknach moda; poza nimi – napis nad paskiem przedmiotów. */
    private static void notify(Component message, int color) {
        StatusLine.post(message, color);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && mc.player != null) mc.player.displayClientMessage(message, true);
    }
}
