package com.amaystrong.mediadisplay.media;

import org.jetbrains.annotations.Nullable;

/** Obsługiwane formaty. Rozpoznawane po zawartości pliku, nie po rozszerzeniu. */
public enum MediaFormat {
    PNG("png", "PNG"),
    JPG("jpg", "JPG"),
    GIF("gif", "GIF");

    public final String extension;
    public final String displayName;

    MediaFormat(String extension, String displayName) {
        this.extension = extension;
        this.displayName = displayName;
    }

    public boolean animated() {
        return this == GIF;
    }

    @Nullable
    public static MediaFormat detect(byte[] data) {
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A) {
            return PNG;
        }
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return JPG;
        }
        if (data.length >= 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8'
                && (data[4] == '7' || data[4] == '9') && data[5] == 'a') {
            return GIF;
        }
        return null;
    }

    public static MediaFormat byOrdinal(int i) {
        MediaFormat[] v = values();
        return i >= 0 && i < v.length ? v[i] : PNG;
    }
}
