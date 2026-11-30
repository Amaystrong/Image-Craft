package com.amaystrong.mediadisplay.util;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.HashSet;
import java.util.Set;

/**
 * Plik materiału może mieć drugą nazwę (link twardy) w folderze innego moda, np. BBS. Wtedy jest tylko do odczytu,
 * żeby inny mod nie nadpisał danych MediaDisplay. Pliku tylko do odczytu nie da się w Windows usunąć ani podmienić,
 * więc MediaDisplay zdejmuje ten atrybut przed usunięciem albo nadpisaniem własnego pliku.
 */
public final class MediaFiles {
    private MediaFiles() {}

    /** Pełny skrót SHA-256 (64 małe znaki szesnastkowe) – chroni przed wyjściem poza katalog (Path Traversal). */
    public static boolean isValidId(@Nullable String id) {
        if (id == null || id.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = id.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    public static boolean deleteIfExists(Path p) throws IOException {
        try {
            return Files.deleteIfExists(p);
        } catch (AccessDeniedException ex) {
            setReadOnly(p, false);
            return Files.deleteIfExists(p);
        }
    }

    public static void deleteQuietly(Path p) {
        try {
            deleteIfExists(p);
        } catch (IOException | SecurityException ignored) {
        }
    }

    /** Przed Files.move(…, REPLACE_EXISTING) na istniejący plik. */
    public static void prepareReplace(Path target) {
        if (!Files.exists(target)) return;
        try {
            setReadOnly(target, false);
        } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
        }
    }

    public static void setReadOnly(Path p, boolean readOnly) throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(p, PosixFileAttributeView.class);
        if (posix != null) {
            Set<PosixFilePermission> perms = new HashSet<>(posix.readAttributes().permissions());
            if (readOnly) {
                perms.remove(PosixFilePermission.OWNER_WRITE);
                perms.remove(PosixFilePermission.GROUP_WRITE);
                perms.remove(PosixFilePermission.OTHERS_WRITE);
            } else {
                perms.add(PosixFilePermission.OWNER_WRITE);
            }
            posix.setPermissions(perms);
            return;
        }
        DosFileAttributeView dos = Files.getFileAttributeView(p, DosFileAttributeView.class);
        if (dos != null) dos.setReadOnly(readOnly);
    }
}
