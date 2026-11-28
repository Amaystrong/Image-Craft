package com.amaystrong.mediadisplay.media;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Presety aktualnego serwera po stronie klienta (same dane). */
public final class ClientPresets {
    private static final Map<String, Preset> PRESETS = new ConcurrentHashMap<>();
    private static volatile int revision;

    private ClientPresets() {}

    public static void apply(boolean reset, Collection<Preset> presets, Collection<String> removed) {
        if (reset) PRESETS.clear();
        for (Preset p : presets) PRESETS.put(p.id(), p);
        removed.forEach(PRESETS::remove);
        revision++;
    }

    public static void clear() {
        PRESETS.clear();
        revision++;
    }

    @Nullable
    public static Preset get(String id) {
        return id == null ? null : PRESETS.get(id);
    }

    public static List<Preset> all() {
        return new ArrayList<>(PRESETS.values());
    }

    public static int revision() {
        return revision;
    }
}
