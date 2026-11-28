package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.client.ClientUpload;
import com.amaystrong.mediadisplay.network.ImportUrlPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;

/** Import do biblioteki serwera (tylko OP): link, plik z dysku, schowek. Wspólne dla edytora i biblioteki. */
public final class ImportActions {
    @Nullable
    private static String lastDirectory;

    private ImportActions() {}

    public static boolean isOp() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.hasPermissions(2);
    }

    private static boolean requireOp() {
        if (isOp()) return true;
        StatusLine.post(Component.translatable("error.mediadisplay.no_permission"));
        return false;
    }

    /** @return true, gdy wysłano prośbę o import */
    public static boolean importUrl(String rawUrl, PendingImport pending) {
        String url = rawUrl.trim();
        if (url.isEmpty() || !requireOp()) return false;
        ModNetwork.CHANNEL.sendToServer(new ImportUrlPacket(url));
        pending.expectUrlImport();
        StatusLine.post(Component.translatable("message.mediadisplay.importing"));
        return true;
    }

    public static void pickFile(PendingImport pending) {
        if (!requireOp()) return;
        String result;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(5);
            filters.put(stack.UTF8("*.png"));
            filters.put(stack.UTF8("*.jpg"));
            filters.put(stack.UTF8("*.jpeg"));
            filters.put(stack.UTF8("*.gif"));
            filters.put(stack.UTF8("*.PNG"));
            filters.flip();
            result = TinyFileDialogs.tinyfd_openFileDialog(
                    Component.translatable("gui.mediadisplay.file_dialog").getString(),
                    lastDirectory, filters, Component.translatable("gui.mediadisplay.file_filter").getString(), false);
        } catch (Throwable t) {
            MediaDisplay.LOGGER.warn("Okno wyboru pliku niedostepne", t);
            StatusLine.post(Component.translatable("error.mediadisplay.file_dialog"));
            return;
        }
        if (result == null || result.isBlank()) return;
        Path path = Path.of(result);
        Path parent = path.getParent();
        if (parent != null) lastDirectory = parent + java.io.File.separator;
        pending.expectUpload(ClientUpload.uploadFile(path));
    }

    public static void paste(PendingImport pending) {
        if (!requireOp()) return;
        ClipboardImport.Result r = ClipboardImport.read();
        if (r instanceof ClipboardImport.Url u) {
            importUrl(u.url(), pending);
        } else if (r instanceof ClipboardImport.FileRef f) {
            pending.expectUpload(ClientUpload.uploadFile(f.path()));
        } else if (r instanceof ClipboardImport.Bitmap b) {
            pending.expectUpload(ClientUpload.upload(b.png(), "schowek.png"));
        } else {
            StatusLine.post(Component.translatable("message.mediadisplay.clipboard_empty"), StatusLine.C_ERROR);
        }
    }
}
