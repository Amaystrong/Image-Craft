package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.cache.ClientCache;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.network.CatalogSyncPacket;
import com.amaystrong.mediadisplay.network.EditorSyncPacket;
import com.amaystrong.mediadisplay.util.MediaFiles;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Obsługa pakietów serwera, które dotykają klas tylko klienta (cache, tekstury, ekrany). */
public final class ClientPacketHandlers {
    private ClientPacketHandlers() {}

    public static void catalog(CatalogSyncPacket p) {
        ClientCatalog.apply(p.reset(), p.entries());
        // Nowe lub usunięte materiały (w świecie jednoosobowym także nowe pliki na dysku) – sprawdzenia od nowa.
        ClientCache.invalidatePresence();
        if (!p.entries().isEmpty() && !p.complete()) {
            ClientCache.claimForCurrentServer(p.entries().stream().map(MediaEntry::id).filter(MediaFiles::isValidId).toList());
        }
        List<String> validRemoved = p.removed().stream().filter(MediaFiles::isValidId).toList();
        if (!validRemoved.isEmpty()) {
            // Trwałe usunięcie przez OP: anulowanie pobrań, zwolnienie tekstur i cache (chyba że plik współdzielony).
            ClientCatalog.remove(validRemoved);
            DownloadManager.forget(validRemoved);
            MediaTextureManager.forget(validRemoved);
            ClientCache.forgetForCurrentServer(validRemoved);
        }
        if (p.complete()) {
            Set<String> ids = new HashSet<>();
            for (MediaEntry e : ClientCatalog.all()) ids.add(e.id());
            ClientCache.syncCurrentServer(ids);
        }
    }

    public static void editorSync(EditorSyncPacket p) {
        MediaEditorScreen editor = MediaEditorScreen.current();
        if (editor != null && editor.pos().equals(p.pos())) editor.serverCorrection(p.seq(), p.config());
    }
}
