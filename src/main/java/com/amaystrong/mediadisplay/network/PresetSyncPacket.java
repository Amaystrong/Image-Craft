package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.media.ClientPresets;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.server.PresetLibrary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Serwer → klient: presety biblioteki (pełna lista przy wejściu – reset, potem nowe i usunięte). */
public record PresetSyncPacket(boolean reset, List<Preset> presets, List<String> removed) {

    public static void encode(PresetSyncPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.reset);
        int n = Math.min(p.presets.size(), PresetLibrary.MAX_TOTAL);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) p.presets.get(i).write(buf);
        ModNetwork.writeIds(buf, p.removed);
    }

    public static PresetSyncPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        int n = buf.readVarInt();
        if (n < 0 || n > PresetLibrary.MAX_TOTAL) throw new IllegalArgumentException("Invalid preset count: " + n);
        List<Preset> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(Preset.read(buf));
        List<String> removed = ModNetwork.readIds(buf);
        return new PresetSyncPacket(reset, list, removed);
    }

    public static void handle(PresetSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        ClientPresets.apply(p.reset, p.presets, p.removed);
    }
}
