package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.ClientUpload;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Oczekiwanie na materiał właśnie importowany przez tego gracza – do automatycznego wyboru po imporcie.
 * Przy imporcie wielu plików wybierany jest pierwszy gotowy.
 */
public final class PendingImport {
    private static final long TIMEOUT_MS = 120_000;

    /** Numer importu plików (kolejka przesyłania); 0 – brak. */
    private int uploadSerial;
    @Nullable
    private Set<String> known;
    private long until;

    /** Zwracaj wszystkie pliki importu po kolei (slajdy), a nie tylko pierwszy. */
    private boolean collectAll;
    /** Ile wyników bieżącego importu już zwrócono. */
    private int taken;

    public PendingImport collectAll(boolean all) {
        this.collectAll = all;
        return this;
    }

    public boolean collectsAll() {
        return collectAll;
    }

    /** Przesyłane pliki; serial z kolejki przesyłania (0 = nic nie ruszyło). */
    public void expectUpload(int serial) {
        if (serial <= 0) return;
        // Pliki dorzucone do trwającego importu – bez powtarzania już zwróconych.
        if (serial != uploadSerial) taken = ClientUpload.results(serial).size();
        this.uploadSerial = serial;
        this.known = null;
    }

    /** Import z linku – pierwszy nowy materiał dodany przez tego gracza. */
    public void expectUrlImport() {
        this.uploadSerial = 0;
        this.known = new HashSet<>();
        for (MediaEntry e : ClientCatalog.all()) known.add(e.id());
        this.until = Util.getMillis() + TIMEOUT_MS;
    }

    /** Materiał, który właśnie się pojawił (raz), albo null. */
    @Nullable
    public MediaEntry poll() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        if (uploadSerial > 0 && collectAll) {
            List<String> ready = ClientUpload.results(uploadSerial);
            while (taken < ready.size()) {
                MediaEntry e = ClientCatalog.get(ready.get(taken++));
                if (e != null) return e;
            }
            if (!ClientUpload.active(uploadSerial)) uploadSerial = 0;
            return null;
        }
        if (uploadSerial > 0) {
            String id = ClientUpload.firstResult(uploadSerial);
            MediaEntry pick = id != null ? ClientCatalog.get(id) : null;
            if (pick != null) {
                uploadSerial = 0;
                return pick;
            }
            if (!ClientUpload.active(uploadSerial)) uploadSerial = 0; // koniec importu bez żadnego materiału
            return null;
        }
        if (known == null) return null;
        if (Util.getMillis() > until) {
            known = null;
            return null;
        }
        MediaEntry pick = null;
        for (MediaEntry e : ClientCatalog.all()) {
            if (known.contains(e.id()) || !e.authorId().equals(mc.player.getUUID())) continue;
            if (pick == null || e.importedAt() > pick.importedAt()) pick = e;
        }
        if (pick != null) known = null;
        return pick;
    }
}
