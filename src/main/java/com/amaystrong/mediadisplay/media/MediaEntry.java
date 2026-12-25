package com.amaystrong.mediadisplay.media;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/**
 * Wpis biblioteki serwera.
 *
 * @param id     pełny SHA-256 zawartości pliku (hex, małe litery)
 * @param frames liczba klatek (1 dla obrazów statycznych)
 */
public record MediaEntry(String id, String name, MediaFormat format, int width, int height, long size, int frames,
                         UUID authorId, String authorName, long importedAt, String folder) {

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(id, 64);
        buf.writeUtf(name, 256);
        buf.writeVarInt(format.ordinal());
        buf.writeVarInt(width);
        buf.writeVarInt(height);
        buf.writeVarLong(size);
        buf.writeVarInt(frames);
        buf.writeUUID(authorId);
        buf.writeUtf(authorName, 64);
        buf.writeLong(importedAt);
        buf.writeUtf(folder, 256);
    }

    public static MediaEntry read(FriendlyByteBuf buf) {
        return new MediaEntry(buf.readUtf(64), buf.readUtf(256), MediaFormat.byOrdinal(buf.readVarInt()), buf.readVarInt(),
                buf.readVarInt(), buf.readVarLong(), buf.readVarInt(), buf.readUUID(), buf.readUtf(64), buf.readLong(),
                buf.readUtf(256));
    }

    public String fileName() {
        return id + "." + format.extension;
    }

    /** Szerokość do wysokości. */
    public double aspect() {
        return (double) Math.max(1, width) / Math.max(1, height);
    }

    public String resolution() {
        return width + " × " + height;
    }
}
