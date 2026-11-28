package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Serwer → klient: katalog biblioteki (pełny przy wejściu – reset, albo nowe wpisy). */
public record CatalogSyncPacket(boolean reset, List<MediaEntry> entries) {

    public static void encode(CatalogSyncPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.reset);
        buf.writeVarInt(p.entries.size());
        for (MediaEntry e : p.entries) e.write(buf);
    }

    public static CatalogSyncPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        int n = buf.readVarInt();
        List<MediaEntry> list = new ArrayList<>(Math.min(n, 1024));
        for (int i = 0; i < n; i++) list.add(MediaEntry.read(buf));
        return new CatalogSyncPacket(reset, list);
    }

    public static void handle(CatalogSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        ClientCatalog.apply(p.reset, p.entries);
    }
}
