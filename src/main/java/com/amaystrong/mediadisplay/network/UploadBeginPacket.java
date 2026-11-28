package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.PacketLimiter;
import com.amaystrong.mediadisplay.server.UploadManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Klient → serwer: początek przesyłania pliku (tylko OP).
 *
 * @param continuation kolejny plik tego samego importu wielu plików (bez odstępu między importami)
 */
public record UploadBeginPacket(int uploadId, String name, int size, boolean continuation) {

    public static void encode(UploadBeginPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.uploadId);
        buf.writeUtf(p.name, 256);
        buf.writeVarInt(p.size);
        buf.writeBoolean(p.continuation);
    }

    public static UploadBeginPacket decode(FriendlyByteBuf buf) {
        return new UploadBeginPacket(buf.readVarInt(), buf.readUtf(256), buf.readVarInt(), buf.readBoolean());
    }

    public static void handle(UploadBeginPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null) return;
        if (!PacketLimiter.allow(player, PacketLimiter.Kind.UPLOAD)) {
            UploadManager.retryLater(player, p.uploadId);
            return;
        }
        UploadManager.begin(player, p.uploadId, p.name, p.size, p.continuation);
    }
}
