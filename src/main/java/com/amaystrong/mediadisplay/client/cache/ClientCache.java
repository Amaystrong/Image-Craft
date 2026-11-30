package com.amaystrong.mediadisplay.client.cache;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.util.MediaFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trwały cache klienta wewnątrz instancji gry: mediadisplay/cache/
 * images/, gifs/, thumbnails/, downloads/ (nieukończone), servers/, cache_index.json.
 * Pliki nazwane pełnym SHA-256; jeden plik może służyć wielu serwerom.
 */
public final class ClientCache {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    static final class Info {
        String format;
        long size;
        long lastUsed;
        /** Ścieżkę skopiowano dla innego moda („Kopiuj ścieżkę”) – limit cache nie usuwa pliku automatycznie. */
        boolean pinned;
        final Set<String> servers = new LinkedHashSet<>();
    }

    private static final Map<String, Info> INDEX = new HashMap<>();
    private static boolean loaded;
    private static boolean dirty;
    /** Indeks zapisywany zbiorczo – najwyżej co tyle ms (zamiast po każdym pobranym pliku). */
    private static final long SAVE_INTERVAL_MS = 5_000;
    private static long lastSaveMs;

    /** Katalogi cache już utworzone w tej sesji – bez sprawdzania dysku przy każdym zapytaniu o ścieżkę. */
    private static final Set<String> CREATED_DIRS = ConcurrentHashMap.newKeySet();

    /**
     * Krótka pamięć wyniku „czy plik jest na dysku” – renderowanie i menedżer pobierania pytają o to co klatkę
     * dla każdego obrazu. Czyszczona przy każdej zmianie plików cache (pobranie, usunięcie, czyszczenie, katalog).
     */
    private static final long PRESENCE_TTL_MS = 5_000;
    private static final int PRESENCE_MAX = 20_000;
    private record Presence(boolean present, long until) {}
    private static final Map<Path, Presence> PRESENCE = new ConcurrentHashMap<>();

    private ClientCache() {}

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("mediadisplay").resolve("cache");
    }

    static Path dir(String name) {
        Path p = root().resolve(name);
        if (!CREATED_DIRS.contains(name)) {
            try {
                Files.createDirectories(p);
                CREATED_DIRS.add(name);
            } catch (IOException ignored) {
            }
        }
        return p;
    }

    /** Plik jest na dysku (i ma oczekiwany rozmiar, gdy {@code expectedSize >= 0}) – z krótką pamięcią wyniku. */
    private static boolean exists(Path p, long expectedSize) {
        long now = System.currentTimeMillis();
        Presence cached = PRESENCE.get(p);
        if (cached != null && now < cached.until()) return cached.present();
        boolean present;
        try {
            present = Files.isRegularFile(p) && (expectedSize < 0 || Files.size(p) == expectedSize);
        } catch (IOException ex) {
            present = false;
        }
        if (PRESENCE.size() >= PRESENCE_MAX) PRESENCE.clear();
        PRESENCE.put(p, new Presence(present, now + PRESENCE_TTL_MS));
        return present;
    }

    /** Pliki cache albo katalog biblioteki się zmieniły – kolejne sprawdzenia czytają dysk od nowa. */
    public static void invalidatePresence() {
        PRESENCE.clear();
    }

    private static Path safeResolve(Path dir, String fileName) {
        Path base = dir.toAbsolutePath().normalize();
        Path p = base.resolve(fileName).normalize();
        if (!p.startsWith(base)) throw new IllegalArgumentException("Invalid cache file name: " + fileName);
        return p;
    }

    public static Path fileFor(String id, MediaFormat format) {
        if (!MediaFiles.isValidId(id)) throw new IllegalArgumentException("Invalid media id");
        return safeResolve(dir(format == MediaFormat.GIF ? "gifs" : "images"), id + "." + format.extension);
    }

    public static Path thumbnailFor(String id) {
        if (!MediaFiles.isValidId(id)) throw new IllegalArgumentException("Invalid media id");
        return safeResolve(dir("thumbnails"), id + ".png");
    }

    static Path partFor(String id, boolean thumbnail) {
        if (!MediaFiles.isValidId(id)) throw new IllegalArgumentException("Invalid media id");
        return safeResolve(dir("downloads"), id + (thumbnail ? ".thumb" : "") + ".part");
    }

    /** W grze jednoosobowej klient czyta pliki prosto z biblioteki świata (bez podwójnych kopii). */
    @Nullable
    private static MediaLibrary localLibrary() {
        Minecraft mc = Minecraft.getInstance();
        return mc.hasSingleplayerServer() ? MediaLibrary.get() : null;
    }

    public static boolean isLocalWorld() {
        return localLibrary() != null;
    }

    /** Plik do wyświetlenia albo null, gdy jeszcze go nie ma. */
    @Nullable
    public static Path resolve(MediaEntry e) {
        if (!MediaFiles.isValidId(e.id())) return null;
        MediaLibrary lib = localLibrary();
        if (lib != null) {
            Path p = lib.fileFor(e);
            return exists(p, -1) ? p : null;
        }
        Path p = fileFor(e.id(), e.format());
        return exists(p, e.size()) ? p : null;
    }

    @Nullable
    public static Path resolveThumbnail(String id) {
        if (!MediaFiles.isValidId(id)) return null;
        MediaLibrary lib = localLibrary();
        Path p = lib != null ? lib.thumbnailFor(id) : thumbnailFor(id);
        return exists(p, -1) ? p : null;
    }

    public static boolean has(MediaEntry e) {
        return resolve(e) != null;
    }

    public static String currentServerKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) return "singleplayer";
        ServerData sd = mc.getCurrentServer();
        return sd != null ? sd.ip : "unknown";
    }

    // ------------------------------------------------------------------ indeks

    static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        Path idx = root().resolve("cache_index.json");
        if (!Files.isRegularFile(idx)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(idx, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject files = root.getAsJsonObject("files");
            for (Map.Entry<String, JsonElement> en : files.entrySet()) {
                if (!MediaFiles.isValidId(en.getKey())) continue;
                JsonObject o = en.getValue().getAsJsonObject();
                Info info = new Info();
                info.format = o.get("format").getAsString();
                info.size = o.get("size").getAsLong();
                info.lastUsed = o.get("lastUsed").getAsLong();
                info.pinned = o.has("pinned") && o.get("pinned").getAsBoolean();
                if (o.has("servers")) o.getAsJsonArray("servers").forEach(s -> info.servers.add(s.getAsString()));
                INDEX.put(en.getKey(), info);
            }
        } catch (Exception ex) {
            MediaDisplay.LOGGER.warn("Nie udalo sie wczytac indeksu cache – zostanie odbudowany", ex);
        }
    }

    public static synchronized void markUsed(String id) {
        ensureLoaded();
        Info info = INDEX.get(id);
        if (info != null) {
            long now = System.currentTimeMillis();
            if (now - info.lastUsed > 60_000) {
                info.lastUsed = now;
                dirty = true;
            }
        }
    }

    /** Plik, którego ścieżkę skopiowano: zostaje w cache mimo limitu (usuwa go tylko ręczne czyszczenie). */
    public static synchronized void pin(String id) {
        if (isLocalWorld()) return; // plik leży w folderze świata, nie w cache
        ensureLoaded();
        Info info = INDEX.get(id);
        if (info == null || info.pinned) return;
        info.pinned = true;
        dirty = true;
        save();
    }

    static synchronized void registerDownloaded(MediaEntry e, Set<String> protectedIds) {
        ensureLoaded();
        Info info = INDEX.computeIfAbsent(e.id(), k -> new Info());
        info.format = e.format().name();
        info.size = e.size();
        info.lastUsed = System.currentTimeMillis();
        info.servers.add(currentServerKey());
        dirty = true;
        enforceLimit(protectedIds);
        invalidatePresence();
        // zapis indeksu zbiorczo w saveIfDue()
    }

    public static synchronized long totalSize() {
        ensureLoaded();
        long sum = 0;
        for (Info i : INDEX.values()) sum += i.size;
        return sum;
    }

    public static synchronized int fileCount() {
        ensureLoaded();
        return INDEX.size();
    }

    /** Czy plik o danym rozmiarze zmieści się w limicie (dla pobierania w tle). */
    static synchronized boolean fits(long size) {
        return totalSize() + size <= MediaDisplayConfig.cacheLimitBytes();
    }

    /** Przy przekroczeniu limitu usuwa najdawniej używane pliki, które nie są teraz potrzebne. */
    static synchronized void enforceLimit(Set<String> protectedIds) {
        long limit = MediaDisplayConfig.cacheLimitBytes();
        long total = totalSize();
        if (total <= limit) return;
        List<Map.Entry<String, Info>> candidates = new ArrayList<>(INDEX.entrySet());
        candidates.sort(Comparator.comparingLong(en -> en.getValue().lastUsed));
        for (Map.Entry<String, Info> en : candidates) {
            if (total <= limit) break;
            if (protectedIds.contains(en.getKey()) || en.getValue().pinned) continue;
            MediaFormat fmt;
            try {
                fmt = MediaFormat.valueOf(en.getValue().format);
            } catch (IllegalArgumentException ex) {
                fmt = MediaFormat.PNG;
            }
            MediaFiles.deleteQuietly(fileFor(en.getKey(), fmt));
            total -= en.getValue().size;
            INDEX.remove(en.getKey());
            dirty = true;
        }
        invalidatePresence();
    }

    /**
     * Materiały trwale usunięte z biblioteki bieżącego serwera: plik znika z cache, chyba że potrzebuje go
     * inny serwer tej instancji (wtedy tylko przestaje być przypisany do tego serwera).
     */
    public static synchronized void forgetForCurrentServer(Collection<String> ids) {
        if (isLocalWorld() || ids.isEmpty()) return;
        ensureLoaded();
        String key = currentServerKey();
        for (String id : ids) {
            if (!MediaFiles.isValidId(id)) continue;
            Info info = INDEX.get(id);
            if (info != null) {
                info.servers.remove(key);
                dirty = true;
                if (!info.servers.isEmpty()) continue; // współdzielony z innym serwerem – zostaje
                INDEX.remove(id);
                deleteQuietly(fileFor(id, formatOf(info)));
            }
            deleteQuietly(thumbnailFor(id));
            deleteQuietly(partFor(id, false));
            deleteQuietly(partFor(id, true));
        }
        invalidatePresence();
        save();
    }

    /**
     * Pełny katalog serwera po wejściu: pliki przypisane do tego serwera, których już w nim nie ma
     * (usunięte, gdy gracz był offline), są zwalniane; pliki z cache używane przez ten serwer – przypisywane do niego.
     */
    public static synchronized void syncCurrentServer(Set<String> catalogIds) {
        if (isLocalWorld()) return;
        ensureLoaded();
        String key = currentServerKey();
        List<String> gone = new ArrayList<>();
        for (Map.Entry<String, Info> en : INDEX.entrySet()) {
            boolean inCatalog = catalogIds.contains(en.getKey());
            if (inCatalog && en.getValue().servers.add(key)) dirty = true;
            if (!inCatalog && en.getValue().servers.contains(key)) gone.add(en.getKey());
        }
        if (!gone.isEmpty()) forgetForCurrentServer(gone);
        // bez zmian w plikach – zapis indeksu zbiorczo w saveIfDue()
    }

    /** Nowe materiały serwera, które są już w cache (np. z innego serwera) – przypisanie do tego serwera. */
    public static synchronized void claimForCurrentServer(Collection<String> ids) {
        if (isLocalWorld()) return;
        ensureLoaded();
        String key = currentServerKey();
        for (String id : ids) {
            if (!MediaFiles.isValidId(id)) continue;
            Info info = INDEX.get(id);
            if (info != null && info.servers.add(key)) dirty = true;
        }
    }

    private static MediaFormat formatOf(Info info) {
        try {
            return MediaFormat.valueOf(info.format);
        } catch (IllegalArgumentException | NullPointerException ex) {
            return MediaFormat.PNG;
        }
    }

    private static void deleteQuietly(Path p) {
        MediaFiles.deleteQuietly(p);
    }

    /** Ręczne czyszczenie cache (nie usuwa niczego z serwera). */
    public static synchronized void clearAll() {
        ensureLoaded();
        for (String name : new String[]{"images", "gifs", "thumbnails", "downloads"}) {
            Path d = dir(name);
            try (var stream = Files.list(d)) {
                stream.forEach(MediaFiles::deleteQuietly);
            } catch (IOException ignored) {
            }
        }
        INDEX.clear();
        dirty = true;
        invalidatePresence();
        save();
    }

    /** Co tick klienta: zbiorczy zapis zmienionego indeksu (najwyżej co {@link #SAVE_INTERVAL_MS}). */
    public static synchronized void saveIfDue() {
        if (dirty && System.currentTimeMillis() - lastSaveMs >= SAVE_INTERVAL_MS) save();
    }

    public static synchronized void save() {
        if (!dirty) return;
        lastSaveMs = System.currentTimeMillis();
        JsonObject files = new JsonObject();
        for (Map.Entry<String, Info> en : INDEX.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("format", en.getValue().format);
            o.addProperty("size", en.getValue().size);
            o.addProperty("lastUsed", en.getValue().lastUsed);
            if (en.getValue().pinned) o.addProperty("pinned", true);
            JsonArray servers = new JsonArray();
            en.getValue().servers.forEach(servers::add);
            o.add("servers", servers);
            files.add(en.getKey(), o);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("files", files);
        try {
            Files.createDirectories(root());
            Path target = root().resolve("cache_index.json");
            Path tmp = root().resolve("cache_index.json.tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            MediaFiles.prepareReplace(target);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException ex) {
            MediaDisplay.LOGGER.warn("Nie udalo sie zapisac indeksu cache", ex);
        }
    }
}
