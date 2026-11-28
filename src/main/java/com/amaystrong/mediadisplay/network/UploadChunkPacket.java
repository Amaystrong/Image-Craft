package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.UploadManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: kolejny fragment przesyłanego pliku (≤ 30 000 B – limit pakietu klienta). */
public record UploadChunkPacket(int uploadId, int offset, byte[] data) {
    public static final int MAX_CHUNK = 30_000;

    public static void encode(UploadChunkPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.uploadId);
        buf.writeVarInt(p.offset);
        buf.writeByteArray(p.data);
    }

    public static UploadChunkPacket decode(FriendlyByteBuf buf) {
        return new UploadChunkPacket(buf.readVarInt(), buf.readVarInt(), buf.readByteArray(MAX_CHUNK));
    }

    public static void handle(UploadChunkPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) UploadManager.chunk(player, p.uploadId, p.offset, p.data);
    }
}
