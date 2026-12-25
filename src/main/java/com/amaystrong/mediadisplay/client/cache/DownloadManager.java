package com.amaystrong.mediadisplay.client.cache;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.client.SlideShow;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.network.FileChunkPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.RequestChunkPacket;
import com.amaystrong.mediadisplay.server.ServerTransfer;
import com.amaystrong.mediadisplay.util.MediaFiles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Pobieranie brakujących plików w tle, kawałkami, z priorytetami:
 * widoczne obrazy → ekwipunek → okolica → miniatury → reszta biblioteki.
 * Tempo dostosowuje się do pingu; przy teleportacji i wczytywaniu świata transfer jest wstrzymywany.
 * Nieukończone pliki zostają w downloads/ i są wznawiane, również po ponownym połączeniu.
 */
public final class DownloadManager {
    private static final int CHUNK = ServerTransfer.CHUNK_SIZE;
    private static final long TIMEOUT_MS = 20_000;
    private static final int MAX_FAILURES = 3;
    private static final long MAX_THUMBNAIL_BYTES = 512L * 1024L;
    private static final long MAX_MEDIA_BYTES = 512L * 1024L * 1024L;

    // Priorytety (mniejszy = ważniejszy)
    private static final int P_VISIBLE = 0, P_INVENTORY = 1, P_NEARBY = 2, P_THUMBNAIL = 3, P_REST = 4;

    private static final class Job {
        final MediaEntry entry;
        final boolean thumbnail;
        int priority;
        long total = -1;
        long received;
        long requestedUpTo;
        int inFlight;
        long lastActivity = System.currentTimeMillis();
        boolean finishing;

        Job(MediaEntry entry, boolean thumbnail) {
            this.entry = entry;
            this.thumbnail = thumbnail;
        }

        String key() {
            return DownloadManager.key(entry.id(), thumbnail);
        }

        long expectedSize() {
            return total >= 0 ? total : (thumbnail ? 16 * 1024 : entry.size());
        }
    }

    private static final Map<String, Job> JOBS = new LinkedHashMap<>();
    private static final Map<String, Integer> FAILURES = new HashMap<>();
    private static final Set<String> PROTECTED = new HashSet<>();
    /** Pliki zamówione wprost przez gracza (np. „Kopiuj ścieżkę”) – pobierane od razu, jak widoczne obrazy. */
    private static final Set<String> REQUESTED = new HashSet<>();

    private static int tickCounter;
    private static int pausedTicks;
    private static boolean diskFull;
    /** Po zapełnieniu dysku pobieranie próbuje ponownie co tyle ms (gracz mógł zwolnić miejsce). */
    private static final long DISK_RETRY_MS = 60_000;
    private static long diskFullSince;
    /** Komunikat o pełnym dysku pokazany – bez powtarzania przy kolejnych próbach. */
    private static boolean diskWarned;
    private static Vec3 lastPos;

    // Statystyki do wskaźnika HUD
    private static long sessionTotalBytes;
    private static long sessionDoneBytes;
    private static int sessionTotalFiles;
    private static int sessionDoneFiles;
    private static long bytesThisSecond;
    private static long bytesPerSecond;
    private static long secondStart = System.currentTimeMillis();

    private DownloadManager() {}

    private static String key(String id, boolean thumbnail) {
        return thumbnail ? id + "#t" : id;
    }

    /** Pobierz ten plik możliwie szybko (zamówienie gracza), niezależnie od automatycznego pobierania. */
    public static void request(String id) {
        REQUESTED.add(id);
        FAILURES.remove(key(id, false)); // ponowna próba także po wcześniejszych błędach
        tickCounter = 0; // kolejka przeliczy się w najbliższym ticku
    }

    // ------------------------------------------------------------------ tick

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.getConnection() == null) return;
        // W grze jednoosobowej pliki są czytane prosto z biblioteki świata.
        if (ClientCache.isLocalWorld()) return;

        long now = System.currentTimeMillis();
        if (now - secondStart >= 1000) {
            bytesPerSecond = bytesThisSecond * 1000 / Math.max(1, now - secondStart);
            bytesThisSecond = 0;
            secondStart = now;
        }

        Vec3 pos = player.position();
        if (lastPos != null && pos.distanceToSqr(lastPos) > 16 * 16) pausedTicks = 60; // teleportacja
        lastPos = pos;
        if (mc.screen instanceof ReceivingLevelScreen) pausedTicks = Math.max(pausedTicks, 20);

        if (tickCounter++ % 20 == 0) rebuild(mc, player);
        if (diskFull) {
            if (now - diskFullSince < DISK_RETRY_MS) return;
            diskFull = false; // ponowna próba
        }
        if (pausedTicks > 0) {
            pausedTicks--;
            return;
        }

        int window = window(mc, player);
        int inFlight = 0;
        for (Job j : JOBS.values()) {
            if (j.inFlight > 0 && now - j.lastActivity > TIMEOUT_MS) {
                j.inFlight = 0;
                j.requestedUpTo = j.received; // ponowienie od ostatniego potwierdzonego miejsca
            }
            inFlight += j.inFlight;
        }
        List<Job> ordered = new ArrayList<>(JOBS.values());
        ordered.sort(Comparator.comparingInt(j -> j.priority));
        for (Job j : ordered) {
            if (inFlight >= window) break;
            if (j.finishing) continue;
            while (inFlight < window) {
                if (j.total < 0) {
                    if (j.inFlight > 0) break; // rozmiar znany po pierwszym fragmencie
                } else if (j.requestedUpTo >= j.total) {
                    break;
                }
                ModNetwork.CHANNEL.sendToServer(new RequestChunkPacket(j.entry.id(), j.thumbnail, j.requestedUpTo, CHUNK));
                if (j.inFlight == 0) j.lastActivity = now;
                j.requestedUpTo += CHUNK;
                j.inFlight++;
                inFlight++;
            }
        }
    }

    /** Liczba fragmentów „w drodze” zależna od pingu – wolne łącze nie jest zapychane. */
    private static int window(Minecraft mc, LocalPlayer player) {
        PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(player.getUUID());
        int ping = info == null ? 100 : info.getLatency();
        if (ping > 400) return 1;
        if (ping > 250) return 2;
        if (ping > 120) return 4;
        return 8;
    }

    /** Przelicza, czego potrzebujemy i w jakiej kolejności. */
    private static void rebuild(Minecraft mc, LocalPlayer player) {
        Map<String, Integer> wanted = new HashMap<>(); // klucz → priorytet
        PROTECTED.clear();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1f);

        for (MediaMountBlockEntity be : MountTracker.snapshot()) {
            if (!be.getConfig().hasMedia()) continue;
            Vec3 c = Vec3.atCenterOf(be.getBlockPos());
            Vec3 d = c.subtract(eye);
            boolean inRange = d.length() <= be.getConfig().renderRange + 8;
            boolean inFront = d.normalize().dot(look) > 0.2 || d.length() < 8;
            List<String> now = SlideShow.neededNow(be.getConfig());
            for (String id : be.getConfig().mediaIds()) { // z pokazu slajdów najpierw bieżący i następny
                PROTECTED.add(id);
                want(wanted, id, inRange && inFront && now.contains(id) ? P_VISIBLE : P_NEARBY);
            }
        }
        for (List<ItemStack> stacks : List.of(player.getInventory().items, player.getInventory().offhand)) {
            for (ItemStack stack : stacks) {
                if (stack.getItem() instanceof MediaItem) {
                    for (String id : MediaItem.getConfig(stack).mediaIds()) {
                        PROTECTED.add(id);
                        want(wanted, id, P_INVENTORY);
                    }
                }
            }
        }
        REQUESTED.removeIf(id -> {
            MediaEntry e = ClientCatalog.get(id);
            return e == null || ClientCache.has(e);
        });
        for (String id : REQUESTED) {
            PROTECTED.add(id);
            want(wanted, id, P_VISIBLE);
        }
        // Miniatury całej biblioteki, potem reszta (jeśli automatyczne pobieranie włączone).
        boolean auto = MediaDisplayConfig.autoDownload();
        for (MediaEntry e : ClientCatalog.all()) {
            if (ClientCache.resolveThumbnail(e.id()) == null) wanted.merge(key(e.id(), true), P_THUMBNAIL, Math::min);
            if (auto) want(wanted, e.id(), P_REST);
        }

        // Usuń zadania, które przestały być potrzebne (plik .part zostaje do wznowienia).
        JOBS.entrySet().removeIf(en -> !wanted.containsKey(en.getKey()) && !en.getValue().finishing);

        for (Map.Entry<String, Integer> w : wanted.entrySet()) {
            boolean thumb = w.getKey().endsWith("#t");
            String id = thumb ? w.getKey().substring(0, w.getKey().length() - 2) : w.getKey();
            MediaEntry entry = ClientCatalog.get(id);
            if (entry == null) continue;
            if (FAILURES.getOrDefault(w.getKey(), 0) >= MAX_FAILURES) continue;
            if (thumb ? ClientCache.resolveThumbnail(id) != null : ClientCache.has(entry)) continue;
            if (!thumb && w.getValue() == P_REST && !JOBS.containsKey(w.getKey()) && !ClientCache.fits(entry.size())) continue;
            Job j = JOBS.get(w.getKey());
            if (j == null) {
                j = new Job(entry, thumb);
                Path part = ClientCache.partFor(id, thumb);
                try {
                    if (Files.isRegularFile(part)) {
                        long partSize = Files.size(part);
                        long maxAllowed = thumb ? MAX_THUMBNAIL_BYTES : Math.min(entry.size(), MAX_MEDIA_BYTES);
                        if (partSize > maxAllowed || maxAllowed <= 0) {
                            MediaFiles.deleteQuietly(part);
                        } else {
                            j.received = partSize;
                            j.requestedUpTo = j.received;
                        }
                    }
                } catch (IOException ignored) {
                }
                JOBS.put(w.getKey(), j);
                if (sessionTotalFiles == sessionDoneFiles) { // nowa „sesja” pobierania
                    sessionTotalBytes = 0;
                    sessionDoneBytes = 0;
                    sessionTotalFiles = 0;
                    sessionDoneFiles = 0;
                }
                sessionTotalFiles++;
                sessionTotalBytes += j.expectedSize();
                sessionDoneBytes += j.received;
            }
            j.priority = w.getValue();
        }
    }

    private static void want(Map<String, Integer> wanted, String id, int priority) {
        wanted.merge(id, priority, Math::min);
        // Miniatura szybko pokazuje coś, zanim dotrze pełny plik.
        if (priority <= P_NEARBY && ClientCache.resolveThumbnail(id) == null) wanted.merge(key(id, true), priority, Math::min);
    }

    // ------------------------------------------------------------------ odbiór

    public static void onChunk(FileChunkPacket p) {
        if (!MediaFiles.isValidId(p.id())) return;
        Job j = JOBS.get(key(p.id(), p.thumbnail()));
        if (j == null) return;
        j.inFlight = Math.max(0, j.inFlight - 1);
        j.lastActivity = System.currentTimeMillis();
        Path part = ClientCache.partFor(p.id(), p.thumbnail());
        long maxAllowed = j.thumbnail ? MAX_THUMBNAIL_BYTES : Math.min(j.entry.size(), MAX_MEDIA_BYTES);
        boolean invalidTotal = p.total() <= 0 || p.total() > maxAllowed || (!j.thumbnail && p.total() != j.entry.size());
        if (p.total() < 0 || invalidTotal) {
            JOBS.remove(j.key());
            FAILURES.put(j.key(), MAX_FAILURES);
            MediaFiles.deleteQuietly(part);
            return;
        }
        if (j.total < 0) {
            sessionTotalBytes += p.total() - j.expectedSize();
            j.total = p.total();
        }
        if (p.offset() != j.received) {
            if (p.offset() > j.received) j.requestedUpTo = j.received; // luka – poproś ponownie
            return;
        }
        if (j.received + p.data().length > j.total) {
            JOBS.remove(j.key());
            FAILURES.merge(j.key(), 1, Integer::sum);
            MediaFiles.deleteQuietly(part);
            return;
        }
        try {
            // Katalog sprawdzany raz na plik (na wypadek ręcznego usunięcia folderu cache w trakcie gry).
            if (j.received == 0) Files.createDirectories(part.getParent());
            Files.write(part, p.data(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            onDiskError(e);
            return;
        }
        diskWarned = false; // zapis się udał – przy kolejnym zapełnieniu znów komunikat
        j.received += p.data().length;
        sessionDoneBytes += p.data().length;
        bytesThisSecond += p.data().length;
        if (j.received >= j.total) finish(j, part);
    }

    private static void finish(Job j, Path part) {
        j.finishing = true;
        String id = j.entry.id();
        Set<String> protectedSnapshot = Set.copyOf(PROTECTED);
        CompletableFuture.supplyAsync(() -> {
            try {
                if (j.thumbnail) {
                    byte[] header = new byte[8];
                    try (InputStream in = Files.newInputStream(part)) {
                        int got = in.readNBytes(header, 0, header.length);
                        if (got < 8 || MediaFormat.detect(header) != MediaFormat.PNG) {
                            MediaFiles.deleteQuietly(part);
                            return false;
                        }
                    }
                    Path target = ClientCache.thumbnailFor(id);
                    Files.createDirectories(target.getParent());
                    MediaFiles.prepareReplace(target);
                    Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                    return true;
                }
                if (!sha256(part).equals(id)) {
                    MediaFiles.deleteQuietly(part); // uszkodzony – pobierzemy ponownie
                    return false;
                }
                Path target = ClientCache.fileFor(id, j.entry.format());
                Files.createDirectories(target.getParent());
                MediaFiles.prepareReplace(target);
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException e) {
                MediaFiles.deleteQuietly(part);
                return false;
            }
        }).thenAcceptAsync(ok -> {
            JOBS.remove(j.key());
            sessionDoneFiles++;
            if (ok) ClientCache.invalidatePresence(); // nowy plik na dysku
            if (ok && ClientCatalog.get(id) == null) { // w międzyczasie usunięty z biblioteki
                ClientCache.forgetForCurrentServer(java.util.List.of(id));
                return;
            }
            if (ok) {
                if (!j.thumbnail) ClientCache.registerDownloaded(j.entry, protectedSnapshot);
                MediaTextureManager.invalidate(id, j.thumbnail);
            } else {
                FAILURES.merge(j.key(), 1, Integer::sum);
                MediaDisplay.LOGGER.warn("Plik {} nie przeszedl weryfikacji – ponowne pobranie", id);
            }
        }, Minecraft.getInstance());
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            byte[] buf = new byte[65536];
            //noinspection StatementWithEmptyBody
            while (in.read(buf) != -1) {
            }
            return HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void onDiskError(IOException e) {
        if (diskFull) return;
        diskFull = true;
        diskFullSince = System.currentTimeMillis();
        if (diskWarned) return;
        diskWarned = true;
        MediaDisplay.LOGGER.error("Blad zapisu cache MediaDisplay", e);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.translatable("error.mediadisplay.disk_full"), false);
    }

    // ------------------------------------------------------------------ stan

    /** Materiały usunięte z biblioteki serwera – anulowanie pobrań (pliki .part usuwa ClientCache). */
    public static void forget(java.util.Collection<String> ids) {
        for (String id : ids) {
            for (boolean thumb : new boolean[]{false, true}) {
                String k = key(id, thumb);
                FAILURES.remove(k);
                Job j = JOBS.remove(k);
                if (j == null || j.finishing) continue;
                sessionTotalFiles = Math.max(sessionDoneFiles, sessionTotalFiles - 1);
                sessionTotalBytes = Math.max(0, sessionTotalBytes - j.expectedSize());
                sessionDoneBytes = Math.max(0, sessionDoneBytes - j.received);
            }
            PROTECTED.remove(id);
            REQUESTED.remove(id);
        }
    }

    /** Zmieniony limit cache (ustawienia) – od razu usuwa najdawniej używane, niepotrzebne teraz pliki. */
    public static void applyCacheLimit() {
        ClientCache.enforceLimit(new HashSet<>(PROTECTED));
        ClientCache.save();
    }

    public static void reset() {
        JOBS.clear();
        FAILURES.clear();
        PROTECTED.clear();
        REQUESTED.clear();
        diskFull = false;
        diskWarned = false;
        pausedTicks = 0;
        lastPos = null;
        sessionTotalBytes = sessionDoneBytes = 0;
        sessionTotalFiles = sessionDoneFiles = 0;
        ClientCache.invalidatePresence();
        ClientCache.save();
    }

    public static boolean active() {
        return !JOBS.isEmpty();
    }

    public static boolean paused() {
        return pausedTicks > 0;
    }

    public static boolean diskFull() {
        return diskFull;
    }

    public static long sessionTotalBytes() {
        return Math.max(sessionTotalBytes, sessionDoneBytes);
    }

    public static long sessionDoneBytes() {
        return sessionDoneBytes;
    }

    public static int sessionTotalFiles() {
        return sessionTotalFiles;
    }

    public static int sessionDoneFiles() {
        return sessionDoneFiles;
    }

    public static long bytesPerSecond() {
        return bytesPerSecond;
    }
}
