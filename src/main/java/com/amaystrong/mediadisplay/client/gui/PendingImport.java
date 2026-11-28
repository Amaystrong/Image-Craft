package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/** Oczekiwanie na materiał właśnie importowany przez tego gracza – do automatycznego wyboru po imporcie. */
public final class PendingImport {
    private static final long TIMEOUT_MS = 120_000;

    @Nullable
    private String sha;
    @Nullable
    private Set<String> known;
    private long until;

    /** Przesyłany plik – materiał znany po skrócie; null = przesyłanie nie ruszyło. */
    public void expectUpload(@Nullable String sha) {
        if (sha == null) return;
        this.sha = sha;
        this.known = new HashSet<>();
        this.until = Util.getMillis() + TIMEOUT_MS;
    }

    /** Import z linku – pierwszy nowy materiał dodany przez tego gracza. */
    public void expectUrlImport() {
        this.sha = null;
        this.known = new HashSet<>();
        for (MediaEntry e : ClientCatalog.all()) known.add(e.id());
        this.until = Util.getMillis() + TIMEOUT_MS;
    }

    /** Materiał, który właśnie się pojawił (raz), albo null. */
    @Nullable
    public MediaEntry poll() {
        Minecraft mc = Minecraft.getInstance();
        if (known == null || mc.player == null) return null;
        if (Util.getMillis() > until) {
            known = null;
            sha = null;
            return null;
        }
        MediaEntry pick = sha != null ? ClientCatalog.get(sha) : null;
        if (pick == null && sha == null) {
            for (MediaEntry e : ClientCatalog.all()) {
                if (known.contains(e.id()) || !e.authorId().equals(mc.player.getUUID())) continue;
                if (pick == null || e.importedAt() > pick.importedAt()) pick = e;
            }
        }
        if (pick != null) {
            known = null;
            sha = null;
        }
        return pick;
    }
}
