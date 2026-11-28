package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.UploadBeginPacket;
import com.amaystrong.mediadisplay.network.UploadChunkPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Przesyłanie pliku z dysku (lub ze schowka – etap 5) na serwer, kawałkami po 30 KB,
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

    public static void uploadFile(Path path) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        byte[] bytes;
        try {
            if (!Files.isRegularFile(path)) {
                mc.player.displayClientMessage(Component.translatable("error.mediadisplay.file_not_found", path.toString()), false);
                return;
            }
            if (Files.size(path) > MediaDisplayConfig.maxFileSizeBytes()) {
                mc.player.displayClientMessage(Component.translatable("error.mediadisplay.too_large",
                        MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024)), false);
                return;
            }
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            mc.player.displayClientMessage(Component.translatable("error.mediadisplay.file_not_found", path.toString()), false);
            return;
        }
        upload(bytes, path.getFileName().toString());
    }

    public static void upload(byte[] bytes, String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (busy()) {
            mc.player.displayClientMessage(Component.translatable("error.mediadisplay.upload_busy"), false);
            return;
        }
        if (MediaFormat.detect(bytes) == null) {
            mc.player.displayClientMessage(Component.translatable("error.mediadisplay.unsupported"), false);
            return;
        }
        uploadId = nextId++;
        data = bytes;
        sent = 0;
        ModNetwork.CHANNEL.sendToServer(new UploadBeginPacket(uploadId, name, bytes.length));
        mc.player.displayClientMessage(Component.translatable("message.mediadisplay.uploading", name), true);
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
