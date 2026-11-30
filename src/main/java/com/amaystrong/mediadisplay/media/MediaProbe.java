package com.amaystrong.mediadisplay.media;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;

/** Sprawdza rzeczywisty format, wymiary i liczbę klatek; tworzy miniaturę. */
public final class MediaProbe {
    public static final int THUMBNAIL_SIZE = 128;

    private MediaProbe() {}

    public record Result(MediaFormat format, int width, int height, int frames) {}

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Result probe(byte[] data) throws MediaException {
        long maxBytes = MediaDisplayConfig.maxFileSizeBytes();
        if (data.length == 0) throw new MediaException("error.mediadisplay.empty");
        if (data.length > maxBytes) throw new MediaException("error.mediadisplay.too_large", maxBytes / (1024 * 1024));
        MediaFormat format = MediaFormat.detect(data);
        if (format == null) throw new MediaException("error.mediadisplay.unsupported");

        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            ImageReader reader = readerFor(in);
            try {
                // Metadane potrzebne tylko dla GIF-a (rozmiar płótna animacji).
                reader.setInput(in, false, format != MediaFormat.GIF);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                int maxDim = MediaDisplayConfig.maxImageDimension();
                if (w <= 0 || h <= 0) throw new MediaException("error.mediadisplay.corrupt");
                if (w > maxDim || h > maxDim) throw new MediaException("error.mediadisplay.too_big_dimensions", w, h, maxDim);
                int frames = 1;
                if (format == MediaFormat.GIF) {
                    frames = Math.max(1, reader.getNumImages(true));
                    int maxFrames = MediaDisplayConfig.maxGifFrames();
                    if (frames > maxFrames) throw new MediaException("error.mediadisplay.too_many_frames", frames, maxFrames);
                    // Płótno animacji (logiczny ekran GIF-a) – w tym rozmiarze klient składa klatki.
                    int[] screen = gifScreenSize(reader);
                    if (screen != null) {
                        w = screen[0];
                        h = screen[1];
                        if (w > maxDim || h > maxDim) throw new MediaException("error.mediadisplay.too_big_dimensions", w, h, maxDim);
                    }
                    // Każda klatka ma własne wymiary w nagłówku – przy zbyt dużych klient zarezerwowałby ogromną pamięć.
                    for (int i = 1; i < frames; i++) {
                        int fw = reader.getWidth(i), fh = reader.getHeight(i);
                        if (fw <= 0 || fh <= 0) throw new MediaException("error.mediadisplay.corrupt");
                        if (fw > maxDim || fh > maxDim) throw new MediaException("error.mediadisplay.too_big_dimensions", fw, fh, maxDim);
                    }
                    long decoded = (long) w * h * 4L * frames;
                    if (decoded > MediaDisplayConfig.maxGifDecodedBytes()) {
                        throw new MediaException("error.mediadisplay.gif_too_heavy");
                    }
                }
                return new Result(format, w, h, frames);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new MediaException("error.mediadisplay.corrupt");
        }
    }

    /** Miniatura PNG (dłuższy bok 128 px) z pierwszej klatki. */
    public static byte[] thumbnail(byte[] data, Result info) throws MediaException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            ImageReader reader = readerFor(in);
            BufferedImage src;
            try {
                reader.setInput(in, false, true);
                ImageReadParam param = reader.getDefaultReadParam();
                int sub = Math.max(1, Math.max(info.width(), info.height()) / (THUMBNAIL_SIZE * 2));
                param.setSourceSubsampling(sub, sub, 0, 0);
                src = reader.read(0, param);
            } finally {
                reader.dispose();
            }
            double scale = Math.min(1.0, (double) THUMBNAIL_SIZE / Math.max(src.getWidth(), src.getHeight()));
            int tw = Math.max(1, (int) Math.round(src.getWidth() * scale));
            int th = Math.max(1, (int) Math.round(src.getHeight() * scale));
            BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(src, 0, 0, tw, th, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            throw new MediaException("error.mediadisplay.corrupt");
        }
    }

    private static ImageReader readerFor(ImageInputStream in) throws MediaException {
        if (in == null) throw new MediaException("error.mediadisplay.corrupt");
        Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
        if (!readers.hasNext()) throw new MediaException("error.mediadisplay.unsupported");
        return readers.next();
    }

    /** Rozmiar logicznego ekranu GIF-a {szerokość, wysokość} albo null, gdy brak lub nieprawidłowy. */
    @Nullable
    private static int[] gifScreenSize(ImageReader reader) throws IOException {
        IIOMetadata stream = reader.getStreamMetadata();
        if (stream == null) return null;
        Node root = stream.getAsTree("javax_imageio_gif_stream_1.0");
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!"LogicalScreenDescriptor".equals(n.getNodeName()) || !(n instanceof IIOMetadataNode node)) continue;
            try {
                int sw = Integer.parseInt(node.getAttribute("logicalScreenWidth"));
                int sh = Integer.parseInt(node.getAttribute("logicalScreenHeight"));
                return sw > 0 && sh > 0 ? new int[]{sw, sh} : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
