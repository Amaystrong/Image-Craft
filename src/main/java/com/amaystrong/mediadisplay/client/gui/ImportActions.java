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

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Import do biblioteki serwera (tylko OP): link, pliki z dysku (wiele naraz), schowek, przeciąganie plików do okna.
 * Wspólne dla edytora i biblioteki.
 */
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
                    lastDirectory, filters, Component.translatable("gui.mediadisplay.file_filter").getString(), true);
        } catch (Throwable t) {
            MediaDisplay.LOGGER.warn("Okno wyboru pliku niedostepne", t);
            StatusLine.post(Component.translatable("error.mediadisplay.file_dialog"));
            return;
        }
        if (result == null || result.isBlank()) return;
        List<Path> paths = new ArrayList<>();
        for (String part : result.split("\\|")) { // wiele plików: ścieżki rozdzielone znakiem |
            if (part.isBlank()) continue;
            try {
                paths.add(Path.of(part));
            } catch (Exception ignored) {
                // nieprawidłowa ścieżka – pomijamy
            }
        }
        if (paths.isEmpty()) return;
        Path parent = paths.get(0).getParent();
        if (parent != null) lastDirectory = parent + File.separator;
        pending.expectUpload(ClientUpload.enqueueFiles(paths));
    }

    /** Pliki przeciągnięte z Eksploratora do okna gry. */
    public static void dropFiles(List<Path> paths, PendingImport pending) {
        if (paths.isEmpty() || !requireOp()) return;
        pending.expectUpload(ClientUpload.enqueueFiles(paths));
    }

    public static void paste(PendingImport pending) {
        if (!requireOp()) return;
        ClipboardImport.Result r = ClipboardImport.read();
        if (r instanceof ClipboardImport.Url u) {
            importUrl(u.url(), pending);
        } else if (r instanceof ClipboardImport.FileList f) {
            pending.expectUpload(ClientUpload.enqueueFiles(f.paths()));
        } else if (r instanceof ClipboardImport.Bitmap b) {
            pending.expectUpload(ClientUpload.enqueueBytes(b.png(), "schowek.png"));
        } else {
            StatusLine.post(Component.translatable("message.mediadisplay.clipboard_empty"), StatusLine.C_ERROR);
        }
    }
}
