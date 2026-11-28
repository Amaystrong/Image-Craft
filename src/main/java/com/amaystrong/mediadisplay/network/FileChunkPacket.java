package com.amaystrong.mediadisplay.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Serwer → klient: fragment pliku lub miniatury. {@code total < 0} oznacza brak pliku na serwerze. */
public record FileChunkPacket(String id, boolean thumbnail, long offset, long total, byte[] data) {

    public static FileChunkPacket missing(String id, boolean thumbnail) {
        return new FileChunkPacket(id, thumbnail, 0, -1, new byte[0]);
    }

    public static void encode(FileChunkPacket p, FriendlyByteBuf buf) {
        buf.writeUtf(p.id, 64);
        buf.writeBoolean(p.thumbnail);
        buf.writeVarLong(p.offset);
        buf.writeLong(p.total);
        buf.writeByteArray(p.data);
    }

    public static FileChunkPacket decode(FriendlyByteBuf buf) {
        return new FileChunkPacket(buf.readUtf(64), buf.readBoolean(), buf.readVarLong(), buf.readLong(), buf.readByteArray(64 * 1024));
    }

    public static void handle(FileChunkPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.amaystrong.mediadisplay.client.cache.DownloadManager.onChunk(p));
    }
}
