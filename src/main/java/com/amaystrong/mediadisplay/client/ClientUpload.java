package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.media.MediaProbe;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.UploadBeginPacket;
import com.amaystrong.mediadisplay.network.UploadChunkPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Przesyłanie pliku z dysku lub ze schowka na serwer, kawałkami po 30 KB,
 * kilka na tick, żeby nie zapchać łącza gracza.
 */
public final class ClientUpload {
    private static final int CHUNKS_PER_TICK = 4;

    private static int nextId = 1;
    private static int uploadId;
    private static byte[] data;
    private static int sent;

    private ClientUpload() {}

    public static boolean busy() {
        return data != null;
    }

    /** Postęp bieżącego przesyłania 0..1. */
    public static float progress() {
        byte[] d = data;
        return d == null || d.length == 0 ? 1f : (float) sent / d.length;
    }

    /** Komunikat w czacie/pasku akcji i w linii stanu otwartego edytora. */
    private static void say(Component message, boolean overlay) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(message, overlay);
        MediaEditorScreen.onStatus(message);
    }

    /** @return skrót SHA-256 pliku, gdy przesyłanie ruszyło albo plik już jest w bibliotece; inaczej null */
    @Nullable
    public static String uploadFile(Path path) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        byte[] bytes;
        try {
            if (!Files.isRegularFile(path)) {
                say(Component.translatable("error.mediadisplay.file_not_found", path.toString()), false);
                return null;
            }
            if (Files.size(path) > MediaDisplayConfig.maxFileSizeBytes()) {
                say(Component.translatable("error.mediadisplay.import_failed",
                        Component.translatable("error.mediadisplay.too_large", MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024))), false);
                return null;
            }
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            say(Component.translatable("error.mediadisplay.file_not_found", path.toString()), false);
            return null;
        }
        return upload(bytes, path.getFileName().toString());
    }

    /** @return skrót SHA-256 danych, gdy przesyłanie ruszyło albo plik już jest w bibliotece; inaczej null */
    @Nullable
    public static String upload(byte[] bytes, String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        if (busy()) {
            say(Component.translatable("error.mediadisplay.upload_busy"), false);
            return null;
        }
        if (bytes.length > MediaDisplayConfig.maxFileSizeBytes()) {
            say(Component.translatable("error.mediadisplay.import_failed",
                        Component.translatable("error.mediadisplay.too_large", MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024))), false);
            return null;
        }
        if (MediaFormat.detect(bytes) == null) {
            say(Component.translatable("error.mediadisplay.import_failed", Component.translatable("error.mediadisplay.unsupported")), false);
            return null;
        }
        String sha = MediaProbe.sha256(bytes);
        if (ClientCatalog.get(sha) != null) { // ten sam plik już jest – nie przesyłamy drugi raz
            say(Component.translatable("message.mediadisplay.already_in_library", ClientCatalog.get(sha).name()), true);
            return sha;
        }
        uploadId = nextId++;
        data = bytes;
        sent = 0;
        ModNetwork.CHANNEL.sendToServer(new UploadBeginPacket(uploadId, name, bytes.length));
        say(Component.translatable("message.mediadisplay.uploading", name), true);
        return sha;
    }

    public static void tick() {
        if (data == null) return;
        if (Minecraft.getInstance().getConnection() == null) {
            data = null;
            return;
        }
        for (int i = 0; i < CHUNKS_PER_TICK && sent < data.length; i++) {
            int len = Math.min(UploadChunkPacket.MAX_CHUNK, data.length - sent);
            ModNetwork.CHANNEL.sendToServer(new UploadChunkPacket(uploadId, sent, Arrays.copyOfRange(data, sent, sent + len)));
            sent += len;
        }
        if (sent >= data.length) data = null;
    }
}
