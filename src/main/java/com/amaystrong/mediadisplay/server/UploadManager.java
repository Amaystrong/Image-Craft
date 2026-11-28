package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Odbiór plików przesyłanych przez OP (plik lokalny / schowek) – kawałki składane w pamięci. */
public final class UploadManager {
    private static final class Upload {
        final int uploadId;
        final String name;
        final byte[] data;
        int received;

        Upload(int uploadId, String name, int size) {
            this.uploadId = uploadId;
            this.name = name;
            this.data = new byte[size];
        }
    }

    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();

    private UploadManager() {}

    public static void begin(ServerPlayer player, int uploadId, String name, int size) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        if (!MediaCommands.canImport(player)) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.no_permission"));
            return;
        }
        if (size <= 0 || size > MediaDisplayConfig.maxFileSizeBytes()) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.too_large", MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024)));
            return;
        }
        int wait = lib.cooldownRemaining(player);
        if (wait > 0) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.cooldown", wait));
            return;
        }
        UPLOADS.put(player.getUUID(), new Upload(uploadId, MediaLibrary.cleanName(name), size));
    }

    public static void chunk(ServerPlayer player, int uploadId, int offset, byte[] bytes) {
        Upload u = UPLOADS.get(player.getUUID());
        if (u == null || u.uploadId != uploadId) return;
        if (offset != u.received || offset + bytes.length > u.data.length) {
            UPLOADS.remove(player.getUUID());
            player.sendSystemMessage(Component.translatable("error.mediadisplay.upload_broken"));
            return;
        }
        System.arraycopy(bytes, 0, u.data, offset, bytes.length);
        u.received += bytes.length;
        if (u.received == u.data.length) {
            UPLOADS.remove(player.getUUID());
            MediaCommands.runImport(player, u.data, u.name);
        }
    }

    public static void forget(UUID player) {
        UPLOADS.remove(player);
    }

    public static void clear() {
        UPLOADS.clear();
    }
}
