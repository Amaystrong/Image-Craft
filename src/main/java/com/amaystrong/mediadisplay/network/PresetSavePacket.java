package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import com.amaystrong.mediadisplay.server.PresetLibrary;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: zapisz konfigurację z edytora jako preset biblioteki (każdy gracz z Media Item w ręce). */
public record PresetSavePacket(String name, MediaConfig config) {

    public static void encode(PresetSavePacket p, FriendlyByteBuf buf) {
        buf.writeUtf(p.name, 128);
        p.config.write(buf);
    }

    public static PresetSavePacket decode(FriendlyByteBuf buf) {
        return new PresetSavePacket(buf.readUtf(128), MediaConfig.read(buf));
    }

    public static void handle(PresetSavePacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null) return;
        if (!PacketLimiter.allow(player, PacketLimiter.Kind.PRESET)) {
            player.displayClientMessage(Component.translatable("error.mediadisplay.preset_too_fast"), true);
            return;
        }
        if (!ModNetwork.holdsMediaItem(player)) { // edytor, z którego zapisuje się preset, wymaga Media Item w ręce
            player.displayClientMessage(Component.translatable("message.mediadisplay.hold_item"), true);
            return;
        }
        PresetLibrary lib = PresetLibrary.get();
        if (lib == null) return;
        Object result = lib.create(player, p.name, p.config);
        if (result instanceof Preset preset) {
            player.sendSystemMessage(Component.translatable("message.mediadisplay.preset_saved", preset.name()).withStyle(ChatFormatting.GREEN));
        } else {
            String key = (String) result;
            Component msg = switch (key) {
                case "error.mediadisplay.preset_limit" -> Component.translatable(key, PresetLibrary.MAX_PER_PLAYER);
                case "error.mediadisplay.preset_limit_total" -> Component.translatable(key, PresetLibrary.MAX_TOTAL);
                default -> Component.translatable(key);
            };
            player.sendSystemMessage(msg.copy().withStyle(ChatFormatting.RED));
        }
    }
}
