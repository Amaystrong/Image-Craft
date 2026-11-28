package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Serwer → klient: katalog biblioteki. Przy wejściu pełny, stronami ({@code reset} na pierwszej,
 * {@code complete} na ostatniej); potem nowe lub zmienione wpisy oraz identyfikatory usuniętych materiałów.
 */
public record CatalogSyncPacket(boolean reset, List<MediaEntry> entries, List<String> removed, boolean complete) {

    public static CatalogSyncPacket added(List<MediaEntry> entries) {
        return new CatalogSyncPacket(false, entries, List.of(), false);
    }

    public static CatalogSyncPacket removal(List<String> ids) {
        return new CatalogSyncPacket(false, List.of(), ids, false);
    }

    public static void encode(CatalogSyncPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.reset);
        buf.writeBoolean(p.complete);
        buf.writeVarInt(p.entries.size());
        for (MediaEntry e : p.entries) e.write(buf);
        buf.writeVarInt(p.removed.size());
        for (String id : p.removed) buf.writeUtf(id, 64);
    }

    public static CatalogSyncPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        boolean complete = buf.readBoolean();
        int n = buf.readVarInt();
        List<MediaEntry> list = new ArrayList<>(Math.min(n, 1024));
        for (int i = 0; i < n; i++) list.add(MediaEntry.read(buf));
        int r = buf.readVarInt();
        List<String> removed = new ArrayList<>(Math.min(r, 1024));
        for (int i = 0; i < r; i++) removed.add(buf.readUtf(64));
        return new CatalogSyncPacket(reset, list, removed, complete);
    }

    public static void handle(CatalogSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.amaystrong.mediadisplay.client.ClientPacketHandlers.catalog(p));
    }
}
