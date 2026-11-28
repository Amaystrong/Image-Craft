package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/** Klient → serwer: zmiana nazwy lub folderu materiałów (tylko OP). Null – bez zmiany. */
public record LibraryEditPacket(List<String> ids, @Nullable String name, @Nullable String folder) {

    public static void encode(LibraryEditPacket p, FriendlyByteBuf buf) {
        ModNetwork.writeIds(buf, p.ids);
        writeOptional(buf, p.name);
        writeOptional(buf, p.folder);
    }

    public static LibraryEditPacket decode(FriendlyByteBuf buf) {
        return new LibraryEditPacket(ModNetwork.readIds(buf), readOptional(buf), readOptional(buf));
    }

    private static void writeOptional(FriendlyByteBuf buf, @Nullable String s) {
        buf.writeBoolean(s != null);
        if (s != null) buf.writeUtf(s, 256);
    }

    @Nullable
    private static String readOptional(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readUtf(256) : null;
    }

    public static void handle(LibraryEditPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !PacketLimiter.allow(player, PacketLimiter.Kind.LIBRARY)) return;
        if (!player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        if (p.name != null && p.name.isBlank()) return;
        lib.edit(p.ids, p.name, p.folder);
    }
}
