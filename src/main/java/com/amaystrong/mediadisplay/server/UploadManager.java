package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.UploadResultPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Odbiór plików przesyłanych przez OP (plik lokalny, schowek, wiele plików naraz) – kawałki składane w pamięci.
 * Każdy plik kończy się pakietem z wynikiem; klient dopiero wtedy wysyła następny plik z kolejki.
 * Odstęp między importami (importCooldownSeconds) liczy się między importami, a nie między plikami jednego importu.
 */
public final class UploadManager {
    /** Przerwa, po której kolejny plik nie jest już traktowany jako część tego samego importu. */
    private static final long BATCH_IDLE_MS = 60_000;
    /** Maksymalny czas bezczynności w trakcie przesyłania pojedynczego pliku (zwalnia bufor z pamięci). */
    private static final long UPLOAD_IDLE_MS = 30_000;

    private static final class Upload {
        final int uploadId;
        final String name;
        final byte[] data;
        int received;
        long lastActivity = System.currentTimeMillis();

        Upload(int uploadId, String name, int size) {
            this.uploadId = uploadId;
            this.name = name;
            this.data = new byte[size];
        }
    }

    /** Bieżący import wielu plików jednego gracza. */
    private static final class Batch {
        int files;
        long lastActivity;
    }

    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<UUID, Batch> BATCHES = new HashMap<>();

    private UploadManager() {}

    public static void begin(ServerPlayer player, int uploadId, String name, int size, boolean continuation) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) {
            reply(player, uploadId, UploadResultPacket.FAILED, "", null, 0);
            return;
        }
        if (!MediaLibrary.canImport(player)) {
            reply(player, uploadId, UploadResultPacket.FAILED, "", Component.translatable("error.mediadisplay.no_permission"), 0);
            return;
        }
        if (size <= 0 || size > MediaDisplayConfig.maxFileSizeBytes()) {
            reply(player, uploadId, UploadResultPacket.FAILED, "",
                    Component.translatable("error.mediadisplay.too_large", MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024)), 0);
            return;
        }
        UUID id = player.getUUID();
        long now = System.currentTimeMillis();
        Batch batch = BATCHES.get(id);
        boolean sameBatch = continuation && batch != null && now - batch.lastActivity < BATCH_IDLE_MS
                && batch.files < MediaDisplayConfig.maxFilesPerImport();
        if (!sameBatch) {
            int wait = lib.cooldownRemaining(player);
            if (wait > 0) {
                reply(player, uploadId, UploadResultPacket.RETRY, "", Component.translatable("error.mediadisplay.cooldown", wait), wait);
                return;
            }
            batch = new Batch();
            BATCHES.put(id, batch);
        }
        batch.files++;
        batch.lastActivity = now;
        UPLOADS.put(id, new Upload(uploadId, MediaLibrary.cleanName(name), size));
    }

    /** Pakiet pominięty przez limit tempa – klient spróbuje ponownie za chwilę. */
    public static void retryLater(ServerPlayer player, int uploadId) {
        reply(player, uploadId, UploadResultPacket.RETRY, "", null, 1);
    }

    public static void chunk(ServerPlayer player, int uploadId, int offset, byte[] bytes) {
        UUID id = player.getUUID();
        Upload u = UPLOADS.get(id);
        if (u == null || u.uploadId != uploadId) return;
        if (offset != u.received || offset + bytes.length > u.data.length) {
            UPLOADS.remove(id);
            reply(player, uploadId, UploadResultPacket.FAILED, "", Component.translatable("error.mediadisplay.upload_broken"), 0);
            return;
        }
        System.arraycopy(bytes, 0, u.data, offset, bytes.length);
        u.received += bytes.length;
        u.lastActivity = System.currentTimeMillis();
        if (u.received < u.data.length) return;
        UPLOADS.remove(id);
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        touch(id);
        lib.markImport(player);
        lib.importBytes(u.data, u.name, id, player.getGameProfile().getName()).whenCompleteAsync((entry, err) -> {
            touch(id);
            if (err != null || entry == null) {
                reply(player, u.uploadId, UploadResultPacket.FAILED, "", err == null ? null : MediaLibrary.failureReason(err), 0);
            } else {
                reply(player, u.uploadId, UploadResultPacket.OK, entry.id(), null, 0);
            }
        }, player.server);
    }

    static void tick() {
        long now = System.currentTimeMillis();
        if (!UPLOADS.isEmpty()) {
            UPLOADS.values().removeIf(u -> now - u.lastActivity > UPLOAD_IDLE_MS);
        }
        if (!BATCHES.isEmpty()) {
            BATCHES.values().removeIf(b -> now - b.lastActivity >= BATCH_IDLE_MS);
        }
    }

    private static void touch(UUID player) {
        Batch b = BATCHES.get(player);
        if (b != null) b.lastActivity = System.currentTimeMillis();
    }

    private static void reply(ServerPlayer player, int uploadId, int status, String mediaId, @Nullable Component message, int retryAfter) {
        if (player.hasDisconnected()) return;
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new UploadResultPacket(uploadId, status, mediaId, message, retryAfter));
    }

    public static void forget(UUID player) {
        UPLOADS.remove(player);
        BATCHES.remove(player);
    }

    public static void clear() {
        UPLOADS.clear();
        BATCHES.clear();
    }
}
