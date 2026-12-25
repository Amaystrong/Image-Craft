package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaException;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.media.MediaProbe;
import com.amaystrong.mediadisplay.media.MetadataCleaner;
import com.amaystrong.mediadisplay.network.CatalogSyncPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.util.MediaFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Wspólna biblioteka serwera w folderze świata: world/mediadisplay/
 * <ul>
 *     <li>files/&lt;sha256&gt;.&lt;ext&gt; – pliki bez metadanych (GPS, aparat, komentarze)</li>
 *     <li>thumbnails/&lt;sha256&gt;.png – miniatury</li>
 *     <li>library.json – wpisy (nazwa, format, wymiary, autor importu, folder…) i lista trwale usuniętych</li>
 * </ul>
 * Trwale usunięte materiały zostają zapamiętane, żeby ich wystąpienia w niezaładowanych chunkach i kopie
 * w ekwipunkach graczy offline zniknęły przy następnym wczytaniu. Ponowny import przywraca materiał.
 */
public final class MediaLibrary {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MediaDisplay-Import");
        t.setDaemon(true);
        return t;
    });
    @Nullable
    private static volatile MediaLibrary instance;

    private final MinecraftServer server;
    private final Path root;
    private final Path filesDir;
    private final Path thumbsDir;
    private final Path indexFile;
    private final Map<String, MediaEntry> entries = new ConcurrentHashMap<>();
    private final Set<String> deleted = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastImport = new ConcurrentHashMap<>();

    private MediaLibrary(MinecraftServer server) {
        this.server = server;
        this.root = server.getWorldPath(LevelResource.ROOT).resolve("mediadisplay");
        this.filesDir = root.resolve("files");
        this.thumbsDir = root.resolve("thumbnails");
        this.indexFile = root.resolve("library.json");
    }

    @Nullable
    public static MediaLibrary get() {
        return instance;
    }

    public static void start(MinecraftServer server) {
        MediaLibrary lib = new MediaLibrary(server);
        lib.load();
        instance = lib;
    }

    public static void stop() {
        instance = null;
    }

    // ------------------------------------------------------------------ dostęp

    public List<MediaEntry> entries() {
        List<MediaEntry> list = new ArrayList<>(entries.values());
        list.sort(Comparator.comparingLong(MediaEntry::importedAt).reversed());
        return list;
    }

    public Optional<MediaEntry> get(String id) {
        return Optional.ofNullable(entries.get(id));
    }

    /** Materiał trwale usunięty przez OP (i nie zaimportowany ponownie). */
    public boolean isDeleted(String id) {
        return id != null && !id.isEmpty() && deleted.contains(id);
    }

    /** Szerokość do wysokości materiału; 0, gdy nie ma go w bibliotece. */
    public double aspect(String id) {
        MediaEntry e = entries.get(id);
        return e == null ? 0.0 : e.aspect();
    }

    /** Usuwa z konfiguracji materiały, których nie ma w bibliotece (pierwszy obraz i slajdy). */
    public static void dropUnknown(MediaConfig c) {
        MediaLibrary lib = instance;
        c.removeMedia(id -> lib == null || !lib.entries.containsKey(id), id -> lib == null ? 0.0 : lib.aspect(id));
    }

    /** Import nowych materiałów do biblioteki: tylko OP (poziom uprawnień 2+). */
    public static boolean canImport(ServerPlayer player) {
        return player.hasPermissions(2);
    }

    /** Powód nieudanego importu (bez przedrostka „Import nieudany”). */
    public static Component failureReason(Throwable err) {
        Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
        if (cause instanceof MediaException me) return Component.translatable(me.translationKey(), me.args());
        return Component.literal(cause.getClass().getSimpleName());
    }

    public Path fileFor(MediaEntry e) {
        return filesDir.resolve(e.fileName());
    }

    public Path thumbnailFor(String id) {
        return thumbsDir.resolve(id + ".png");
    }

    /** Fragment pliku (lub miniatury) do wysłania graczowi; null, gdy pliku nie ma. */
    @Nullable
    public Chunk readChunk(String id, boolean thumbnail, long offset, int maxLength) {
        if (!MediaFiles.isValidId(id)) return null;
        MediaEntry e = entries.get(id);
        if (e == null) return null;
        Path p = thumbnail ? thumbnailFor(id) : fileFor(e);
        try (RandomAccessFile raf = new RandomAccessFile(p.toFile(), "r")) {
            long total = raf.length();
            if (offset < 0 || offset > total) return null;
            int len = (int) Math.min(maxLength, total - offset);
            byte[] data = new byte[len];
            raf.seek(offset);
            raf.readFully(data);
            return new Chunk(total, data);
        } catch (IOException ex) {
            return null;
        }
    }

    public record Chunk(long total, byte[] data) {}

    // ------------------------------------------------------------------ import

    /** Sprawdza limit tempa importu; zwraca pozostałe sekundy albo 0. */
    public int cooldownRemaining(ServerPlayer player) {
        Long last = lastImport.get(player.getUUID());
        if (last == null) return 0;
        long left = last + MediaDisplayConfig.importCooldownSeconds() * 1000L - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) Math.ceil(left / 1000.0);
    }

    public void markImport(ServerPlayer player) {
        lastImport.put(player.getUUID(), System.currentTimeMillis());
    }

    /**
     * Walidacja → identyfikator → biblioteka → katalog dla graczy. Ciężka praca w osobnym wątku;
     * rejestracja wpisu i wysyłka do graczy w wątku serwera.
     */
    public CompletableFuture<MediaEntry> importBytes(byte[] original, String name, UUID authorId, String authorName) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                MediaProbe.probe(original); // limity sprawdzone, zanim cokolwiek zostanie zdekodowane
                byte[] data = MetadataCleaner.clean(original); // bez GPS i innych metadanych – plik trafi do wszystkich graczy
                MediaProbe.Result info = MediaProbe.probe(data);
                String id = MediaProbe.sha256(data);
                MediaEntry existing = entries.get(id);
                if (existing != null) return existing;
                MediaEntry entry = new MediaEntry(id, cleanName(name), info.format(), info.width(), info.height(), data.length,
                        info.frames(), authorId, authorName, System.currentTimeMillis(), "");
                Files.createDirectories(filesDir);
                Files.createDirectories(thumbsDir);
                JsonStore.writeAtomic(fileFor(entry), data);
                JsonStore.writeAtomic(thumbnailFor(id), MediaProbe.thumbnail(data, info));
                return entry;
            } catch (MediaException e) {
                throw new CompletionException(e);
            } catch (IOException e) {
                MediaDisplay.LOGGER.error("Nie udalo sie zapisac pliku biblioteki", e);
                throw new CompletionException(new MediaException("error.mediadisplay.disk"));
            }
        }, IO).thenApplyAsync(entry -> {
            if (entries.putIfAbsent(entry.id(), entry) == null) {
                deleted.remove(entry.id());
                save();
                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), CatalogSyncPacket.added(List.of(entry)));
            }
            return entry;
        }, server);
    }

    // ------------------------------------------------------------------ zarządzanie (OP)

    /**
     * Trwałe usunięcie materiałów: wpis, plik i miniatura znikają z serwera, klienci dostają komunikat o usunięciu.
     * Sprzątanie świata, ekwipunków i presetów robi {@link LibraryPurge}. Wątek serwera.
     *
     * @return identyfikatory faktycznie usuniętych materiałów
     */
    public List<String> delete(Collection<String> ids) {
        List<String> removed = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        for (String id : ids) {
            MediaEntry e = entries.remove(id);
            if (e == null) continue;
            deleted.add(id);
            removed.add(id);
            files.add(fileFor(e));
            files.add(thumbnailFor(id));
        }
        if (removed.isEmpty()) return removed;
        save();
        CompletableFuture.runAsync(() -> {
            for (Path p : files) {
                try {
                    MediaFiles.deleteIfExists(p);
                } catch (IOException ex) {
                    MediaDisplay.LOGGER.warn("Nie udalo sie usunac {}", p, ex);
                }
            }
        }, IO);
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), CatalogSyncPacket.removal(List.copyOf(removed)));
        return removed;
    }

    /** Zmiana nazwy i/lub folderu (null – bez zmiany). Wątek serwera. */
    public int edit(Collection<String> ids, @Nullable String name, @Nullable String folder) {
        List<MediaEntry> changed = new ArrayList<>();
        for (String id : ids) {
            MediaEntry e = entries.get(id);
            if (e == null) continue;
            MediaEntry n = new MediaEntry(e.id(), name != null ? cleanName(name) : e.name(), e.format(), e.width(), e.height(),
                    e.size(), e.frames(), e.authorId(), e.authorName(), e.importedAt(), folder != null ? cleanFolder(folder) : e.folder());
            if (n.equals(e)) continue;
            entries.put(id, n);
            changed.add(n);
        }
        if (!changed.isEmpty()) {
            save();
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), CatalogSyncPacket.added(changed));
        }
        return changed.size();
    }

    /** Nazwa folderu: bez znaków sterujących, najwyżej 32 znaki; pusta = bez folderu. */
    public static String cleanFolder(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "").replace('\\', '/').trim();
        if (s.length() > 32) s = s.substring(0, 32).trim();
        return s;
    }

    /** Nazwa materiału: bez znaków sterujących, najwyżej 64 znaki (parametry linku usuwa już import z URL). */
    public static String cleanName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "").trim();
        if (s.length() > 64) s = s.substring(0, 64).trim();
        return s.isEmpty() ? "Obraz" : s;
    }

    // ------------------------------------------------------------------ zapis

    /** Wczytanie spisu. Nieczytelny wpis jest pomijany (reszta zostaje), a uszkodzony plik – odtwarzany z kopii i z plików. */
    private void load() {
        JsonStore.Loaded loaded = JsonStore.read(indexFile, "entries");
        boolean damaged = loaded.damaged();
        JsonObject index = loaded.root();
        if (index != null) {
            int bad = 0;
            for (JsonElement el : index.getAsJsonArray("entries")) {
                try {
                    MediaEntry e = readEntry(el.getAsJsonObject());
                    if (Files.isRegularFile(fileFor(e))) {
                        entries.put(e.id(), e);
                    } else {
                        MediaDisplay.LOGGER.warn("Brak pliku biblioteki {} – wpis pominiety", e.fileName());
                    }
                } catch (RuntimeException ex) {
                    bad++;
                    MediaDisplay.LOGGER.warn("Pominieto nieczytelny wpis w {}: {}", indexFile, ex.toString());
                }
            }
            if (index.has("deleted") && index.get("deleted").isJsonArray()) {
                for (JsonElement el : index.getAsJsonArray("deleted")) {
                    if (!el.isJsonPrimitive()) continue;
                    String id = el.getAsString();
                    if (MediaFiles.isValidId(id) && !entries.containsKey(id)) deleted.add(id);
                }
            }
            if (bad > 0) {
                if (!damaged) JsonStore.keepDamaged(indexFile);
                damaged = true;
            }
        }
        if (damaged) {
            recoverFromFiles();
            save();
        }
        if (index != null || damaged) MediaDisplay.LOGGER.info("Biblioteka MediaDisplay: {} materialow", entries.size());
    }

    private static MediaEntry readEntry(JsonObject o) {
        String id = o.get("id").getAsString();
        if (!MediaFiles.isValidId(id)) throw new IllegalArgumentException("invalid id: " + id);
        return new MediaEntry(
                id,
                cleanName(o.get("name").getAsString()),
                MediaFormat.valueOf(o.get("format").getAsString()),
                o.get("width").getAsInt(),
                o.get("height").getAsInt(),
                o.get("size").getAsLong(),
                o.has("frames") ? o.get("frames").getAsInt() : 1,
                UUID.fromString(o.get("authorId").getAsString()),
                o.get("authorName").getAsString(),
                o.get("importedAt").getAsLong(),
                o.has("folder") ? cleanFolder(o.get("folder").getAsString()) : "");
    }

    /** Po uszkodzeniu spisu: pliki z dysku, których w nim brakuje, wracają do biblioteki (bez dawnej nazwy i autora). */
    private void recoverFromFiles() {
        if (!Files.isDirectory(filesDir)) return;
        List<Path> files;
        try (Stream<Path> list = Files.list(filesDir)) {
            files = list.filter(Files::isRegularFile).toList();
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie odczytac {}", filesDir, ex);
            return;
        }
        int recovered = 0;
        for (Path p : files) {
            String fileName = p.getFileName().toString();
            int dot = fileName.indexOf('.');
            String id = dot < 0 ? fileName : fileName.substring(0, dot);
            if (!MediaFiles.isValidId(id) || entries.containsKey(id) || deleted.contains(id)) continue;
            try {
                byte[] data = Files.readAllBytes(p);
                if (!MediaProbe.sha256(data).equals(id)) continue; // niedokończony albo zmieniony plik
                MediaProbe.Result info = MediaProbe.probe(data);
                MediaEntry e = new MediaEntry(id, "Odzyskany " + id.substring(0, 8), info.format(), info.width(), info.height(),
                        data.length, info.frames(), new UUID(0L, 0L), "?", Files.getLastModifiedTime(p).toMillis(), "");
                if (!Files.isRegularFile(fileFor(e))) continue; // rozszerzenie nie pasuje do zawartości
                entries.put(id, e);
                recovered++;
            } catch (IOException | MediaException | RuntimeException ex) {
                MediaDisplay.LOGGER.warn("Nie udalo sie odzyskac pliku {}: {}", p, ex.toString());
            }
        }
        if (recovered > 0) MediaDisplay.LOGGER.warn("Odzyskano {} materialow z plikow na dysku", recovered);
    }

    public void save() {
        JsonArray arr = new JsonArray();
        for (MediaEntry e : entries()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", e.id());
            o.addProperty("name", e.name());
            o.addProperty("format", e.format().name());
            o.addProperty("width", e.width());
            o.addProperty("height", e.height());
            o.addProperty("size", e.size());
            o.addProperty("frames", e.frames());
            o.addProperty("authorId", e.authorId().toString());
            o.addProperty("authorName", e.authorName());
            o.addProperty("importedAt", e.importedAt());
            o.addProperty("folder", e.folder());
            arr.add(o);
        }
        JsonArray gone = new JsonArray();
        for (String id : deleted) gone.add(id);
        JsonObject root = new JsonObject();
        root.addProperty("version", 2);
        root.add("entries", arr);
        root.add("deleted", gone);
        try {
            JsonStore.write(indexFile, GSON.toJson(root));
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie zapisac {}", indexFile, ex);
        }
    }
}
