package com.amaystrong.mediadisplay.client.texture;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tekstury multimediów w pamięci GPU. Dysk (cache) jest oddzielony od RAM/VRAM:
 * dekodowanie asynchroniczne, jedna tekstura na materiał współdzielona przez wszystkie wystąpienia,
 * zwalnianie tekstur nieużywanych od 60 s.
 */
public final class MediaTextureManager {
    private static final long UNUSED_RELEASE_MS = 60_000;
    private static final ExecutorService DECODE = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MediaDisplay-Decode");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private enum State { LOADING, READY, FAILED }

    private static final class Tex {
        State state = State.LOADING;
        ResourceLocation location;
        long lastUsed = System.currentTimeMillis();
    }

    private static final Map<String, Tex> FULL = new HashMap<>();
    private static final Map<String, Tex> THUMBS = new HashMap<>();
    private static int tickCounter;

    private MediaTextureManager() {}

    /** Tekstura pełnego obrazu albo null (jeszcze nie ma pliku / trwa dekodowanie). */
    @Nullable
    public static ResourceLocation get(String id) {
        return lookup(id, false);
    }

    @Nullable
    public static ResourceLocation getThumbnail(String id) {
        return lookup(id, true);
    }

    @Nullable
    private static ResourceLocation lookup(String id, boolean thumbnail) {
        Map<String, Tex> map = thumbnail ? THUMBS : FULL;
        Tex t = map.get(id);
        if (t != null) {
            t.lastUsed = System.currentTimeMillis();
            return t.state == State.READY ? t.location : null;
        }
        Path file;
        if (thumbnail) {
            file = ClientCache.resolveThumbnail(id);
        } else {
            MediaEntry entry = ClientCatalog.get(id);
            file = entry == null ? null : ClientCache.resolve(entry);
        }
        if (file == null) return null;
        Tex tex = new Tex();
        map.put(id, tex);
        if (!thumbnail) ClientCache.markUsed(id);
        ResourceLocation location = MediaDisplay.id((thumbnail ? "thumb/" : "media/") + id);
        CompletableFuture.supplyAsync(() -> decode(file), DECODE).whenCompleteAsync((image, err) -> {
            if (map.get(id) != tex) { // w międzyczasie unieważniona
                if (image != null) image.close();
                return;
            }
            if (err != null || image == null) {
                tex.state = State.FAILED;
                MediaDisplay.LOGGER.warn("Nie udalo sie zdekodowac {}: {}", file.getFileName(), err == null ? "null" : err.getMessage());
                return;
            }
            DynamicTexture dyn = new DynamicTexture(image);
            dyn.setFilter(true, false);
            Minecraft.getInstance().getTextureManager().register(location, dyn);
            tex.location = location;
            tex.state = State.READY;
        }, Minecraft.getInstance());
        return null;
    }

    /** PNG/JPG/GIF (pierwsza klatka) → NativeImage. Wykonywane poza wątkiem renderowania. */
    private static NativeImage decode(Path file) {
        BufferedImage img;
        try {
            img = ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (img == null) throw new RuntimeException("unsupported image");
        int w = img.getWidth();
        int h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        NativeImage out = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int c = argb[row + x];
                int a = (c >>> 24) & 0xFF, r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                out.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r); // NativeImage używa ABGR
            }
        }
        return out;
    }

    /** Plik właśnie pobrany – usuń stan FAILED/LOADING, by wczytać go ponownie. */
    public static void invalidate(String id, boolean thumbnail) {
        Map<String, Tex> map = thumbnail ? THUMBS : FULL;
        Tex t = map.get(id);
        if (t != null && t.state != State.READY) map.remove(id);
    }

    /** Materiały usunięte z biblioteki – zwolnienie tekstur z pamięci karty graficznej. */
    public static void forget(java.util.Collection<String> ids) {
        for (String id : ids) {
            release(FULL.remove(id));
            release(THUMBS.remove(id));
        }
    }

    private static void release(@Nullable Tex t) {
        if (t != null && t.location != null) Minecraft.getInstance().getTextureManager().release(t.location);
    }

    public static void tick() {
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
            if (t.location != null) Minecraft.getInstance().getTextureManager().release(t.location);
            it.remove();
        }
    }

    public static void clear() {
        for (Tex t : FULL.values()) if (t.location != null) Minecraft.getInstance().getTextureManager().release(t.location);
        for (Tex t : THUMBS.values()) if (t.location != null) Minecraft.getInstance().getTextureManager().release(t.location);
        FULL.clear();
        THUMBS.clear();
    }
}
