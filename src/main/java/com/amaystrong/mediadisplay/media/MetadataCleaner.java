package com.amaystrong.mediadisplay.media;

import com.amaystrong.mediadisplay.MediaDisplayConfig;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Set;

/**
 * Usuwa z pliku dane, których nie widać na obrazie: położenie GPS, datę, model aparatu, komentarze, wbudowane
 * miniatury i wszystko dopisane za końcem obrazu. Plik trafia potem do każdego gracza, więc nie może ich zawierać.
 * <p>
 * Piksele zostają bez zmian (usuwane są tylko całe sekcje pliku), z jednym wyjątkiem: JPG z zapisanym obrotem
 * (typowe zdjęcie z telefonu) jest obracany naprawdę i zapisywany od nowa, bo razem z metadanymi zniknęłaby
 * informacja o obrocie. Drugie czyszczenie już wyczyszczonego pliku niczego nie zmienia, więc skrót SHA-256
 * policzony u gracza i na serwerze jest ten sam.
 */
public final class MetadataCleaner {
    /** Sekcje PNG potrzebne do poprawnego wyświetlenia obrazu; pozostałe (tEXt, iTXt, eXIf, tIME…) znikają. */
    private static final Set<String> PNG_KEEP = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB",
            "iCCP", "sBIT", "bKGD", "pHYs");
    private static final int ORIENTATION_NORMAL = 1;

    private MetadataCleaner() {}

    /** Zwraca plik bez metadanych (ten sam obiekt, gdy nie było czego usuwać). */
    public static byte[] clean(byte[] data) throws MediaException {
        MediaFormat format = MediaFormat.detect(data);
        if (format == null) throw new MediaException("error.mediadisplay.unsupported");
        try {
            byte[] out = switch (format) {
                case PNG -> cleanPng(data);
                case JPG -> cleanJpeg(data);
                case GIF -> cleanGif(data);
            };
            return Arrays.equals(out, data) ? data : out;
        } catch (IOException | RuntimeException e) {
            throw new MediaException("error.mediadisplay.corrupt");
        }
    }

    // ------------------------------------------------------------------ PNG

    private static byte[] cleanPng(byte[] d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(d.length);
        out.write(d, 0, 8);
        int p = 8;
        while (p + 12 <= d.length) {
            long len = u32(d, p);
            if (len > d.length - p - 12L) throw new IOException("truncated PNG");
            String type = new String(d, p + 4, 4, StandardCharsets.ISO_8859_1);
            int size = (int) len + 12;
            if (PNG_KEEP.contains(type)) out.write(d, p, size);
            p += size;
            if (type.equals("IEND")) return out.toByteArray();
        }
        throw new IOException("PNG without IEND");
    }

    // ------------------------------------------------------------------ JPG

    private static byte[] cleanJpeg(byte[] d) throws IOException, MediaException {
        int orientation = jpegOrientation(d);
        if (orientation != ORIENTATION_NORMAL) return stripJpeg(rewriteJpeg(d, orientation));
        try {
            return stripJpeg(d);
        } catch (IOException e) { // nietypowy układ sekcji – zostają same piksele
            return stripJpeg(rewriteJpeg(d, orientation));
        }
    }

    /** Usuwa sekcje APPn (poza JFIF, profilem kolorów i znacznikiem Adobe) i komentarze; ucina wszystko za końcem obrazu. */
    private static byte[] stripJpeg(byte[] d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(d.length);
        out.write(d, 0, 2);
        int p = 2;
        while (p + 1 < d.length) {
            if (d[p] != (byte) 0xFF) throw new IOException("bad JPEG marker");
            int marker = d[p + 1] & 0xFF;
            if (marker == 0xFF) { // wypełnienie
                p++;
                continue;
            }
            if (marker == 0xD9) break; // koniec obrazu
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { // bez długości
                out.write(d, p, 2);
                p += 2;
                continue;
            }
            if (p + 4 > d.length) break;
            int end = p + 2 + u16(d, p + 2);
            if (end < p + 4 || end > d.length) throw new IOException("bad JPEG segment");
            if (keepSegment(d, p, marker, end)) out.write(d, p, end - p);
            p = end;
            if (marker == 0xDA) { // dane obrazu – do następnego prawdziwego znacznika
                int s = p;
                while (p + 1 < d.length) {
                    int next = d[p + 1] & 0xFF;
                    if (d[p] == (byte) 0xFF && next != 0x00 && next != 0xFF && !(next >= 0xD0 && next <= 0xD7)) break;
                    p++;
                }
                if (p + 1 >= d.length) p = d.length; // plik ucięty bez znacznika końca
                out.write(d, s, p - s);
            }
        }
        out.write(0xFF);
        out.write(0xD9);
        return out.toByteArray();
    }

    private static boolean keepSegment(byte[] d, int p, int marker, int end) {
        if (marker == 0xFE) return false; // komentarz
        if (marker < 0xE0 || marker > 0xEF) return true;
        return switch (marker) {
            case 0xE0 -> startsWith(d, p + 4, end, "JFIF\0");
            case 0xE2 -> startsWith(d, p + 4, end, "ICC_PROFILE\0");
            case 0xEE -> startsWith(d, p + 4, end, "Adobe");
            default -> false; // EXIF, XMP, IPTC, dane producenta
        };
    }

    /** Obrót zapisany w EXIF (1–8); 1, gdy go nie ma albo jest nieczytelny. */
    static int jpegOrientation(byte[] d) {
        int p = 2;
        while (p + 4 <= d.length && d[p] == (byte) 0xFF) {
            int marker = d[p + 1] & 0xFF;
            if (marker == 0xFF) {
                p++;
                continue;
            }
            if (marker == 0xDA || marker == 0xD9) break;
            int end = p + 2 + u16(d, p + 2);
            if (end < p + 4 || end > d.length) break;
            if (marker == 0xE1 && startsWith(d, p + 4, end, "Exif\0\0")) return tiffOrientation(d, p + 10, end);
            p = end;
        }
        return ORIENTATION_NORMAL;
    }

    private static int tiffOrientation(byte[] d, int base, int end) {
        if (base + 8 > end) return ORIENTATION_NORMAL;
        boolean little = d[base] == 'I' && d[base + 1] == 'I';
        if (!little && !(d[base] == 'M' && d[base + 1] == 'M')) return ORIENTATION_NORMAL;
        long ifd = base + tiff32(d, base + 4, little);
        if (ifd < base || ifd + 2 > end) return ORIENTATION_NORMAL;
        int count = tiff16(d, (int) ifd, little);
        for (int i = 0; i < count; i++) {
            long e = ifd + 2 + i * 12L;
            if (e + 12 > end) break;
            if (tiff16(d, (int) e, little) == 0x0112) {
                int v = tiff16(d, (int) e + 8, little);
                return v >= 1 && v <= 8 ? v : ORIENTATION_NORMAL;
            }
        }
        return ORIENTATION_NORMAL;
    }

    /** Obraca piksele tak, jak pokazałaby je galeria telefonu, i zapisuje JPG od nowa w wysokiej jakości. */
    private static byte[] rewriteJpeg(byte[] d, int orientation) throws IOException, MediaException {
        BufferedImage src;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(d))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("no JPEG reader");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                int max = MediaDisplayConfig.maxImageDimension(); // przed rezerwacją pamięci na piksele
                if (w > max || h > max) throw new MediaException("error.mediadisplay.too_big_dimensions", w, h, max);
                src = reader.read(0);
            } finally {
                reader.dispose();
            }
        }
        int w = src.getWidth(), h = src.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D g = dst.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(src, transform(orientation, w, h), null);
        } finally {
            g.dispose();
        }
        byte[] out = writeJpeg(dst, 0.95f);
        // Limit rozmiaru pliku sprawdza serwer; obrócone zdjęcie nie może go przekroczyć tylko przez ponowny zapis.
        return out.length > MediaDisplayConfig.maxFileSizeBytes() ? writeJpeg(dst, 0.8f) : out;
    }

    /** Przekształcenie wg znaczenia pola Orientation w EXIF. */
    private static AffineTransform transform(int orientation, int w, int h) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);   // odbicie w poziomie
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);  // 180°
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);   // odbicie w pionie
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);    // zamiana osi
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);   // 90° w prawo
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);  // zamiana osi + 180°
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);   // 90° w lewo
            default -> new AffineTransform();
        };
    }

    private static byte[] writeJpeg(BufferedImage img, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(out);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    // ------------------------------------------------------------------ GIF

    /** Usuwa komentarze i dane programów (np. XMP); zostają klatki, ich czasy i zapętlenie. */
    private static byte[] cleanGif(byte[] d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(d.length);
        if (d.length < 13) throw new IOException("truncated GIF");
        int p = 13 + colorTable(d[10]);
        if (p > d.length) throw new IOException("truncated GIF");
        out.write(d, 0, p);
        while (p < d.length) {
            int start = p;
            int type = d[p] & 0xFF;
            boolean keep = true;
            if (type == 0x3B) break; // koniec pliku
            if (type == 0x21 && p + 2 < d.length) { // rozszerzenie
                int label = d[p + 1] & 0xFF;
                if (label == 0xFE) keep = false;
                else if (label == 0xFF) keep = startsWith(d, p + 3, d.length, "NETSCAPE2.0") || startsWith(d, p + 3, d.length, "ANIMEXTS1.0");
                p = skipBlocks(d, p + 2);
            } else if (type == 0x2C && p + 10 < d.length) { // klatka
                p = skipBlocks(d, p + 10 + colorTable(d[p + 9]) + 1);
            } else { // śmieci albo ucięty plik – dalej nic czytelnego nie ma
                break;
            }
            if (keep) out.write(d, start, p - start);
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    private static int colorTable(byte flags) {
        return (flags & 0x80) != 0 ? 3 << ((flags & 7) + 1) : 0;
    }

    /** Pozycja za ciągiem podbloków (zakończonym zerem) albo koniec pliku, gdy jest ucięty. */
    private static int skipBlocks(byte[] d, int p) {
        while (p < d.length) {
            int n = d[p] & 0xFF;
            p += n + 1;
            if (n == 0) return p;
        }
        return d.length;
    }

    // ------------------------------------------------------------------ odczyt liczb

    private static boolean startsWith(byte[] d, int p, int end, String s) {
        if (p + s.length() > end) return false;
        for (int i = 0; i < s.length(); i++) if (d[p + i] != (byte) s.charAt(i)) return false;
        return true;
    }

    private static int u16(byte[] d, int p) {
        return (d[p] & 0xFF) << 8 | (d[p + 1] & 0xFF);
    }

    private static long u32(byte[] d, int p) {
        return (long) u16(d, p) << 16 | u16(d, p + 2);
    }

    private static int tiff16(byte[] d, int p, boolean little) {
        return little ? (d[p + 1] & 0xFF) << 8 | (d[p] & 0xFF) : u16(d, p);
    }

    private static long tiff32(byte[] d, int p, boolean little) {
        return little ? (long) tiff16(d, p + 2, true) << 16 | tiff16(d, p, true) : u32(d, p);
    }
}
