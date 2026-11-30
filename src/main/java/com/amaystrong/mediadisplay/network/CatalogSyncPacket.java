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
        int n = Math.min(p.entries.size(), ModNetwork.MAX_IDS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) p.entries.get(i).write(buf);
        ModNetwork.writeIds(buf, p.removed);
    }

    public static CatalogSyncPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        boolean complete = buf.readBoolean();
        int n = buf.readVarInt();
        if (n < 0 || n > ModNetwork.MAX_IDS) throw new IllegalArgumentException("Invalid catalog entry count: " + n);
        List<MediaEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(MediaEntry.read(buf));
        List<String> removed = ModNetwork.readIds(buf);
        return new CatalogSyncPacket(reset, list, removed, complete);
    }

    public static void handle(CatalogSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.amaystrong.mediadisplay.client.ClientPacketHandlers.catalog(p));
    }
}
