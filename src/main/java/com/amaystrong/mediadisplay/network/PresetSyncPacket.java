package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.media.ClientPresets;
import com.amaystrong.mediadisplay.media.Preset;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Serwer → klient: presety biblioteki (pełna lista przy wejściu – reset, potem nowe i usunięte). */
public record PresetSyncPacket(boolean reset, List<Preset> presets, List<String> removed) {

    public static void encode(PresetSyncPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.reset);
        buf.writeVarInt(p.presets.size());
        for (Preset preset : p.presets) preset.write(buf);
        buf.writeVarInt(p.removed.size());
        for (String id : p.removed) buf.writeUtf(id, 64);
    }

    public static PresetSyncPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        int n = buf.readVarInt();
        List<Preset> list = new ArrayList<>(Math.min(n, 1024));
        for (int i = 0; i < n; i++) list.add(Preset.read(buf));
        int r = buf.readVarInt();
        List<String> removed = new ArrayList<>(Math.min(r, 1024));
        for (int i = 0; i < r; i++) removed.add(buf.readUtf(64));
        return new PresetSyncPacket(reset, list, removed);
    }

    public static void handle(PresetSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        ClientPresets.apply(p.reset, p.presets, p.removed);
    }
}
