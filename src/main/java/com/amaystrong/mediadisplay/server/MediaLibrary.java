package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaException;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.media.MediaProbe;
import com.amaystrong.mediadisplay.network.CatalogSyncPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Wspólna biblioteka serwera w folderze świata: world/mediadisplay/
 * <ul>
 *     <li>files/&lt;sha256&gt;.&lt;ext&gt; – oryginalne pliki</li>
 *     <li>thumbnails/&lt;sha256&gt;.png – miniatury</li>
 *     <li>library.json – wpisy (nazwa, format, wymiary, autor importu…)</li>
 * </ul>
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

    static void start(MinecraftServer server) {
        MediaLibrary lib = new MediaLibrary(server);
        lib.load();
        instance = lib;
    }

    static void stop() {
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

    /** Wyszukiwanie dla komend: pełny id, prefiks id (min. 6 znaków), nazwa dokładna, fragment nazwy. */
    public Optional<MediaEntry> find(String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return Optional.empty();
        MediaEntry exact = entries.get(q);
        if (exact != null) return Optional.of(exact);
        List<MediaEntry> all = entries();
        if (q.length() >= 6) {
            for (MediaEntry e : all) if (e.id().startsWith(q)) return Optional.of(e);
        }
        for (MediaEntry e : all) if (e.name().toLowerCase(Locale.ROOT).equals(q)) return Optional.of(e);
        for (MediaEntry e : all) if (e.name().toLowerCase(Locale.ROOT).contains(q)) return Optional.of(e);
        return Optional.empty();
    }

    public Path root() {
        return root;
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
    public CompletableFuture<MediaEntry> importBytes(byte[] data, String name, UUID authorId, String authorName) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                MediaProbe.Result info = MediaProbe.probe(data);
                String id = MediaProbe.sha256(data);
                MediaEntry existing = entries.get(id);
                if (existing != null) return existing;
                MediaEntry entry = new MediaEntry(id, cleanName(name), info.format(), info.width(), info.height(), data.length,
                        info.frames(), authorId, authorName, System.currentTimeMillis(), "");
                Files.createDirectories(filesDir);
                Files.createDirectories(thumbsDir);
                writeAtomic(fileFor(entry), data);
                writeAtomic(thumbnailFor(id), MediaProbe.thumbnail(data, info));
                return entry;
            } catch (MediaException e) {
                throw new CompletionException(e);
            } catch (IOException e) {
                MediaDisplay.LOGGER.error("Nie udalo sie zapisac pliku biblioteki", e);
                throw new CompletionException(new MediaException("error.mediadisplay.disk"));
            }
        }, IO).thenApplyAsync(entry -> {
            if (entries.putIfAbsent(entry.id(), entry) == null) {
                save();
                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new CatalogSyncPacket(false, List.of(entry)));
            }
            return entry;
        }, server);
    }

    public static String cleanName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "").trim();
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        if (s.length() > 64) s = s.substring(0, 64);
        return s.isEmpty() ? "Obraz" : s;
    }

    // ------------------------------------------------------------------ zapis

    private void load() {
        if (!Files.isRegularFile(indexFile)) return;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(indexFile, StandardCharsets.UTF_8));
            JsonArray arr = root.getAsJsonObject().getAsJsonArray("entries");
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                MediaEntry e = new MediaEntry(
                        o.get("id").getAsString(),
                        o.get("name").getAsString(),
                        MediaFormat.valueOf(o.get("format").getAsString()),
                        o.get("width").getAsInt(),
                        o.get("height").getAsInt(),
                        o.get("size").getAsLong(),
                        o.has("frames") ? o.get("frames").getAsInt() : 1,
                        UUID.fromString(o.get("authorId").getAsString()),
                        o.get("authorName").getAsString(),
                        o.get("importedAt").getAsLong(),
                        o.has("folder") ? o.get("folder").getAsString() : "");
                if (Files.isRegularFile(fileFor(e))) {
                    entries.put(e.id(), e);
                } else {
                    MediaDisplay.LOGGER.warn("Brak pliku biblioteki {} – wpis pominiety", e.fileName());
                }
            }
            MediaDisplay.LOGGER.info("Biblioteka MediaDisplay: {} materialow", entries.size());
        } catch (Exception ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie wczytac {}", indexFile, ex);
        }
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
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("entries", arr);
        try {
            Files.createDirectories(this.root);
            writeAtomic(indexFile, GSON.toJson(root).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie zapisac {}", indexFile, ex);
        }
    }

    private static void writeAtomic(Path target, byte[] data) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
