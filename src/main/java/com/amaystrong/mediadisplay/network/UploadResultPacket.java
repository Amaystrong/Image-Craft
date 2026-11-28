package com.amaystrong.mediadisplay.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Serwer → klient: wynik przesłanego pliku. Klient czeka na niego przed wysłaniem kolejnego pliku z kolejki,
 * więc import wielu plików nie zasypuje serwera.
 *
 * @param mediaId       identyfikator materiału (OK) albo pusty
 * @param message       powód błędu albo oczekiwania; null przy OK
 * @param retryAfterSec przy RETRY: po ilu sekundach wysłać ten sam plik ponownie
 */
public record UploadResultPacket(int uploadId, int status, String mediaId, @Nullable Component message, int retryAfterSec) {
    public static final int OK = 0;
    public static final int FAILED = 1;
    public static final int RETRY = 2;

    public static void encode(UploadResultPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.uploadId);
        buf.writeByte(p.status);
        buf.writeUtf(p.mediaId, 64);
        buf.writeBoolean(p.message != null);
        if (p.message != null) buf.writeComponent(p.message);
        buf.writeVarInt(p.retryAfterSec);
    }

    public static UploadResultPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        int status = buf.readByte();
        String mediaId = buf.readUtf(64);
        Component message = buf.readBoolean() ? buf.readComponent() : null;
        return new UploadResultPacket(id, status, mediaId, message, buf.readVarInt());
    }

    public static void handle(UploadResultPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.amaystrong.mediadisplay.client.ClientUpload.onResult(p.uploadId, p.status, p.mediaId, p.message, p.retryAfterSec));
    }
}
