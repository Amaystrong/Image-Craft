package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.LibraryPurge;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** Klient → serwer: trwałe usunięcie materiałów z biblioteki i serwera (tylko OP, bez okna potwierdzenia). */
public record LibraryDeletePacket(List<String> ids) {

    public static void encode(LibraryDeletePacket p, FriendlyByteBuf buf) {
        ModNetwork.writeIds(buf, p.ids);
    }

    public static LibraryDeletePacket decode(FriendlyByteBuf buf) {
        return new LibraryDeletePacket(ModNetwork.readIds(buf));
    }

    public static void handle(LibraryDeletePacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !PacketLimiter.allow(player, PacketLimiter.Kind.LIBRARY)) return;
        if (!player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        List<String> removed = lib.delete(p.ids);
        LibraryPurge.purge(player.server, Set.copyOf(removed));
        player.displayClientMessage(Component.translatable("message.mediadisplay.deleted", removed.size()), true);
    }
}
