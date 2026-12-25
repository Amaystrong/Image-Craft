package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.PacketLimiter;
import com.amaystrong.mediadisplay.server.PresetLibrary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** Klient → serwer: usuń presety (autor albo OP). */
public record PresetDeletePacket(List<String> ids) {

    public static void encode(PresetDeletePacket p, FriendlyByteBuf buf) {
        ModNetwork.writeIds(buf, p.ids);
    }

    public static PresetDeletePacket decode(FriendlyByteBuf buf) {
        return new PresetDeletePacket(ModNetwork.readIds(buf));
    }

    public static void handle(PresetDeletePacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null) return;
        if (!PacketLimiter.allow(player, PacketLimiter.Kind.PRESET)) {
            player.displayClientMessage(Component.translatable("error.mediadisplay.preset_too_fast"), true);
            return;
        }
        PresetLibrary lib = PresetLibrary.get();
        if (lib == null) return;
        int n = lib.delete(player, p.ids);
        player.displayClientMessage(Component.translatable(n > 0 ? "message.mediadisplay.presets_deleted" : "error.mediadisplay.preset_not_yours", n), true);
    }
}
