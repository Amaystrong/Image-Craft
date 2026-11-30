package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.ServerTransfer;
import com.amaystrong.mediadisplay.util.MediaFiles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: poproszę o fragment pliku (klient sam steruje tempem i kolejnością). */
public record RequestChunkPacket(String id, boolean thumbnail, long offset, int length) {

    public static void encode(RequestChunkPacket p, FriendlyByteBuf buf) {
        buf.writeUtf(p.id, 64);
        buf.writeBoolean(p.thumbnail);
        buf.writeVarLong(p.offset);
        buf.writeVarInt(p.length);
    }

    public static RequestChunkPacket decode(FriendlyByteBuf buf) {
        return new RequestChunkPacket(buf.readUtf(64), buf.readBoolean(), buf.readVarLong(), buf.readVarInt());
    }

    public static void handle(RequestChunkPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || p.offset < 0 || p.length <= 0 || !MediaFiles.isValidId(p.id)) return;
        ServerTransfer.enqueue(player, new ServerTransfer.Request(p.id, p.thumbnail, p.offset, p.length));
    }
}
