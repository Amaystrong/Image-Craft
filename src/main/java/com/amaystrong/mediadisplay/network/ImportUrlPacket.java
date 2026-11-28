package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.MediaCommands;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: import z bezpośredniego adresu (pobieranie i walidacja na serwerze). */
public record ImportUrlPacket(String url) {

    public static void encode(ImportUrlPacket p, FriendlyByteBuf buf) {
        buf.writeUtf(p.url, 2048);
    }

    public static ImportUrlPacket decode(FriendlyByteBuf buf) {
        return new ImportUrlPacket(buf.readUtf(2048));
    }

    public static void handle(ImportUrlPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null && PacketLimiter.allow(player, PacketLimiter.Kind.LIBRARY)) MediaCommands.startUrlImport(player, p.url);
    }
}
