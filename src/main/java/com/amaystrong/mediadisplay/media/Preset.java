package com.amaystrong.mediadisplay.media;

import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/**
 * Preset biblioteki: materiał + zapisana konfiguracja (skala, obroty, przesunięcia, krycie, punkt zakotwiczenia,
 * strony, zasięg). Wspólny dla serwera; można go wziąć do ręki albo do ekwipunku.
 */
public record Preset(String id, String name, MediaConfig config, UUID authorId, String authorName, long createdAt) {

    public String mediaId() {
        return config.mediaId;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(id, 64);
        buf.writeUtf(name, 64);
        config.write(buf);
        buf.writeUUID(authorId);
        buf.writeUtf(authorName, 64);
        buf.writeLong(createdAt);
    }

    public static Preset read(FriendlyByteBuf buf) {
        return new Preset(buf.readUtf(64), buf.readUtf(64), MediaConfig.read(buf), buf.readUUID(), buf.readUtf(64), buf.readLong());
    }
}
