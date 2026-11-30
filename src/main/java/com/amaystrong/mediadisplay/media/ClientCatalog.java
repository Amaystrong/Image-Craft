package com.amaystrong.mediadisplay.media;

import com.amaystrong.mediadisplay.util.MediaFiles;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Katalog biblioteki aktualnego serwera po stronie klienta (same dane, bez klas klienta,
 * więc można go bezpiecznie czytać np. w tooltipie przedmiotu).
 */
public final class ClientCatalog {
    private static final Map<String, MediaEntry> ENTRIES = new ConcurrentHashMap<>();
    private static volatile int revision;

    private ClientCatalog() {}

    public static void apply(boolean reset, Collection<MediaEntry> entries) {
        if (reset) ENTRIES.clear();
        for (MediaEntry e : entries) {
            if (MediaFiles.isValidId(e.id()) && e.width() > 0 && e.height() > 0 && e.size() > 0) {
                ENTRIES.put(e.id(), e);
            }
        }
        revision++;
    }

    public static void remove(Collection<String> ids) {
        ids.forEach(ENTRIES::remove);
        revision++;
    }

    public static void clear() {
        ENTRIES.clear();
        revision++;
    }

    @Nullable
    public static MediaEntry get(String id) {
        return id == null || id.isEmpty() ? null : ENTRIES.get(id);
    }

    public static List<MediaEntry> all() {
        return new ArrayList<>(ENTRIES.values());
    }

    public static int revision() {
        return revision;
    }
}
