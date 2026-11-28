package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.UploadManager;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: początek przesyłania pliku (tylko OP). */
public record UploadBeginPacket(int uploadId, String name, int size) {

    public static void encode(UploadBeginPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.uploadId);
        buf.writeUtf(p.name, 256);
        buf.writeVarInt(p.size);
    }

    public static UploadBeginPacket decode(FriendlyByteBuf buf) {
        return new UploadBeginPacket(buf.readVarInt(), buf.readUtf(256), buf.readVarInt());
    }

    public static void handle(UploadBeginPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null && PacketLimiter.allow(player, PacketLimiter.Kind.LIBRARY)) UploadManager.begin(player, p.uploadId, p.name, p.size);
    }
}
