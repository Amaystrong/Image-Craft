package com.amaystrong.mediadisplay.client.texture;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tekstury multimediów w pamięci GPU. Dysk (cache) jest oddzielony od RAM/VRAM:
 * dekodowanie asynchroniczne, jedna tekstura (dla GIF-a – zestaw klatek) na materiał współdzielona przez wszystkie
 * wystąpienia, klatki GIF wysyłane do karty stopniowo, zwalnianie tekstur nieużywanych od 60 s.
 * Faza GIF-a liczona z czasu gry serwera – wszyscy gracze widzą tę samą klatkę.
 */
public final class MediaTextureManager {
    private static final long UNUSED_RELEASE_MS = 60_000;
    /** Ile danych klatek GIF wysyłać do karty graficznej na tick (płynność gry). */
    private static final long UPLOAD_BYTES_PER_TICK = 24L * 1024 * 1024;
    private static final ExecutorService DECODE = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MediaDisplay-Decode");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    /** Domyślne odtwarzanie (podgląd w bibliotece). */
    private static final MediaConfig DEFAULT_PLAYBACK = new MediaConfig();

    private enum State { LOADING, READY, FAILED }

    private static final class Tex {
        final String name;
        State state = State.LOADING;
        /** Obraz statyczny albo pierwsza klatka. */
        ResourceLocation location;
        /** Klatki GIF-a (null dla obrazu statycznego). */
        ResourceLocation[] frames;
        /** Koniec każdej klatki w ms od początku animacji. */
        int[] ends;
        int uploaded;
        /** Obrys do wytłoczenia (z pierwszej klatki); null dla miniatur. */
        volatile ExtrudeShape shape;
        final ArrayDeque<NativeImage> pending = new ArrayDeque<>();
        long lastUsed = System.currentTimeMillis();

        Tex(String name) {
            this.name = name;
        }

        boolean animated() {
            return frames != null && frames.length > 1 && uploaded >= frames.length;
        }

        int durationMs() {
            return ends == null || ends.length == 0 ? 0 : ends[ends.length - 1];
        }
    }

    private static final Map<String, Tex> FULL = new HashMap<>();
    private static final Map<String, Tex> THUMBS = new HashMap<>();
    private static int tickCounter;
    private static int generation;

    private MediaTextureManager() {}

    /** Bieżąca klatka wg ustawień odtwarzania wystąpienia i wspólnego czasu gry. */
    @Nullable
    public static ResourceLocation frame(String id, MediaConfig playback) {
        Tex t = lookup(id, false);
        if (t == null || t.state != State.READY) return null;
        if (!t.animated()) return t.location;
        int total = t.durationMs();
        if (total <= 0) return t.location;
        long elapsed = playback.animElapsedMs(AnimClock.gameTicks());
        long phase = playback.animLoop ? Math.floorMod(elapsed, total) : Math.min(elapsed, total - 1L);
        int idx = Arrays.binarySearch(t.ends, (int) phase + 1);
        if (idx < 0) idx = -idx - 1;
        return t.frames[Math.min(idx, t.frames.length - 1)];
    }

    /** Podgląd w bibliotece: animacja z domyślnymi ustawieniami. */
    @Nullable
    public static ResourceLocation preview(String id) {
        return frame(id, DEFAULT_PLAYBACK);
    }

    @Nullable
    public static ResourceLocation getThumbnail(String id) {
        Tex t = lookup(id, true);
        return t != null && t.state == State.READY ? t.location : null;
    }

    /** Obrys kształtu do wytłoczenia; prostokąt, dopóki obraz się nie wczyta. */
    public static ExtrudeShape shape(String id) {
        Tex t = FULL.get(id);
        ExtrudeShape s = t == null || t.state != State.READY ? null : t.shape;
        return s != null ? s : ExtrudeShape.RECT;
    }

    /** Długość animacji w ms (0 – obraz statyczny albo GIF jeszcze niewczytany). */
    public static int durationMs(String id) {
        Tex t = FULL.get(id);
        return t != null && t.animated() ? t.durationMs() : 0;
    }

    @Nullable
    private static Tex lookup(String id, boolean thumbnail) {
        Map<String, Tex> map = thumbnail ? THUMBS : FULL;
        Tex t = map.get(id);
        if (t != null) {
            t.lastUsed = System.currentTimeMillis();
            return t;
        }
        Path file;
        MediaEntry entry = null;
        if (thumbnail) {
            file = ClientCache.resolveThumbnail(id);
        } else {
            entry = ClientCatalog.get(id);
            file = entry == null ? null : ClientCache.resolve(entry);
        }
        if (file == null) return null;
        Tex tex = new Tex((thumbnail ? "thumb/" : "media/") + id + "/" + (generation++));
        map.put(id, tex);
        if (!thumbnail) ClientCache.markUsed(id);
        boolean gif = entry != null && entry.format() == MediaFormat.GIF && entry.frames() > 1;
        long budget = MediaDisplayConfig.gifMemoryBytes();
        CompletableFuture.supplyAsync(() -> {
                    GifDecoder.Decoded d = gif ? GifDecoder.decode(file, budget) : GifDecoder.single(GifDecoder.decodeStatic(file, thumbnail));
                    if (!thumbnail && d != null && !d.frames().isEmpty()) {
                        try {
                            tex.shape = ExtrudeShape.of(d.frames().get(0));
                        } catch (RuntimeException e) {
                            tex.shape = ExtrudeShape.RECT;
                        }
                    }
                    return d;
                }, DECODE)
                .whenCompleteAsync((decoded, err) -> {
                    if (map.get(id) != tex) { // w międzyczasie unieważniona
                        if (decoded != null) decoded.close();
                        return;
                    }
                    if (err != null || decoded == null || decoded.frames().isEmpty()) {
                        tex.state = State.FAILED;
                        MediaDisplay.LOGGER.warn("Nie udalo sie zdekodowac {}: {}", file.getFileName(), err == null ? "brak klatek" : err.getMessage());
                        if (decoded != null) decoded.close();
                        return;
                    }
                    int n = decoded.frames().size();
                    tex.pending.addAll(decoded.frames());
                    if (n > 1) {
                        tex.frames = new ResourceLocation[n];
                        tex.ends = decoded.ends();
                    }
                    uploadNext(tex); // pierwsza klatka od razu
                    tex.location = tex.frames != null ? tex.frames[0] : frameLocation(tex, 0);
                    tex.state = State.READY;
                }, Minecraft.getInstance());
        return tex;
    }

    private static ResourceLocation frameLocation(Tex tex, int index) {
        return MediaDisplay.id(tex.name + "/" + index);
    }

    /** Wysyła kolejną klatkę do karty graficznej; zwraca liczbę bajtów. Wątek renderowania. */
    private static long uploadNext(Tex tex) {
        NativeImage image = tex.pending.poll();
        if (image == null) return 0;
        long bytes = (long) image.getWidth() * image.getHeight() * 4L;
        ResourceLocation loc = frameLocation(tex, tex.uploaded);
        Minecraft.getInstance().getTextureManager().register(loc, new GpuTexture(image)); // zamyka NativeImage
        if (tex.frames != null) tex.frames[tex.uploaded] = loc;
        if (tex.location == null) tex.location = loc;
        tex.uploaded++;
        return bytes;
    }

    /** Plik właśnie pobrany – usuń stan FAILED/LOADING, by wczytać go ponownie. */
    public static void invalidate(String id, boolean thumbnail) {
        Map<String, Tex> map = thumbnail ? THUMBS : FULL;
        Tex t = map.get(id);
        if (t != null && t.state != State.READY) {
            map.remove(id);
            release(t);
        }
    }

    /** Materiały usunięte z biblioteki – zwolnienie tekstur z pamięci karty graficznej. */
    public static void forget(Collection<String> ids) {
        for (String id : ids) {
            release(FULL.remove(id));
            release(THUMBS.remove(id));
        }
    }

    private static void release(@Nullable Tex t) {
        if (t == null) return;
        NativeImage img;
        while ((img = t.pending.poll()) != null) img.close();
        var tm = Minecraft.getInstance().getTextureManager();
        if (t.frames != null) {
            for (ResourceLocation loc : t.frames) if (loc != null) tm.release(loc);
        } else if (t.location != null) {
            tm.release(t.location);
        }
    }

    public static void tick() {
        // Stopniowe wysyłanie klatek GIF-ów do karty (bez przycięcia przy dużych animacjach).
        long budget = UPLOAD_BYTES_PER_TICK;
        for (Tex t : FULL.values()) {
            while (budget > 0 && !t.pending.isEmpty()) budget -= uploadNext(t);
            if (budget <= 0) break;
        }
        if (++tickCounter % 100 != 0) return;
        long now = System.currentTimeMillis();
        releaseUnused(FULL, now);
        releaseUnused(THUMBS, now);
    }

    private static void releaseUnused(Map<String, Tex> map, long now) {
        Iterator<Map.Entry<String, Tex>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Tex t = it.next().getValue();
            if (now - t.lastUsed < UNUSED_RELEASE_MS) continue;
            if (t.state == State.LOADING) continue;
            release(t);
            it.remove();
        }
    }

    public static void clear() {
        for (Tex t : FULL.values()) release(t);
        for (Tex t : THUMBS.values()) release(t);
        FULL.clear();
        THUMBS.clear();
    }
}
