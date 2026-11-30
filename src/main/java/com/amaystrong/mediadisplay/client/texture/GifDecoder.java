package com.amaystrong.mediadisplay.client.texture;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.mojang.blaze3d.platform.NativeImage;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Dekodowanie obrazów poza wątkiem renderowania. GIF: wszystkie klatki złożone na wspólnym płótnie
 * (przesunięcia, przezroczystość, sposoby usuwania klatek) z czasami trwania; przy dużych animacjach
 * klatki są proporcjonalnie zmniejszane, żeby zmieścić się w limicie pamięci.
 */
final class GifDecoder {
    /** Przeglądarki traktują opóźnienie 0–10 ms jako 100 ms – robimy tak samo. */
    private static final int DEFAULT_DELAY_MS = 100;
    /** Największy akceptowany rozmiar obrazu w nagłówku pliku. */
    private static final int MAX_DIMENSION = 16_384;
    /** Największy bok tekstury po wczytaniu – większe obrazy są zmniejszane (RAM, VRAM, limit karty graficznej). */
    private static final int MAX_TEXTURE_DIM = 8_192;
    private static final int MAX_THUMBNAIL_DIM = 512;
    private static final int MAX_GIF_FRAMES = 5_000;
    /** Twardy limit pojedynczego obrazu/płótna w RAM klienta (chroni przed bombami dekompresyjnymi). */
    private static final long MAX_CANVAS_BYTES = 256L * 1024L * 1024L;

    record Decoded(List<NativeImage> frames, int[] ends) {
        void close() {
            for (NativeImage img : frames) img.close();
        }
    }

    private GifDecoder() {}

    static Decoded single(NativeImage image) {
        List<NativeImage> list = new ArrayList<>(1);
        list.add(image);
        return new Decoded(list, new int[]{DEFAULT_DELAY_MS});
    }

    /** PNG/JPG/GIF (pierwsza klatka) → NativeImage, z ochroną przed nadmiernymi wymiarami. */
    static NativeImage decodeStatic(Path file, boolean thumbnail) {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            if (in == null) throw new RuntimeException("unreadable image stream");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new RuntimeException("unsupported image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                int maxDim = thumbnail ? MAX_THUMBNAIL_DIM : MAX_DIMENSION;
                if (w <= 0 || h <= 0 || w > maxDim || h > maxDim) {
                    throw new RuntimeException("invalid image dimensions: " + w + "x" + h);
                }
                // Co który piksel czytać: bok najwyżej MAX_TEXTURE_DIM i pamięć najwyżej MAX_CANVAS_BYTES.
                int sub = Math.max(1, (int) Math.ceil(Math.max(w, h) / (double) MAX_TEXTURE_DIM));
                long rawBytes = (long) w * h * 4L;
                if (rawBytes > MAX_CANVAS_BYTES) {
                    sub = Math.max(sub, (int) Math.ceil(Math.sqrt((double) rawBytes / MAX_CANVAS_BYTES)));
                }
                ImageReadParam param = reader.getDefaultReadParam();
                if (sub > 1) param.setSourceSubsampling(sub, sub, 0, 0);
                BufferedImage img = reader.read(0, param);
                if (img == null) throw new RuntimeException("unsupported image");
                return toNative(img);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static Decoded decode(Path file, long budgetBytes) {
        List<NativeImage> frames = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (in == null || !readers.hasNext()) return single(decodeStatic(file, false));
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, false);
                int count = reader.getNumImages(true);
                if (count <= 0 || count > MAX_GIF_FRAMES) {
                    throw new RuntimeException("invalid GIF frame count: " + count);
                }
                int sw = -1, sh = -1;
                IIOMetadata stream = reader.getStreamMetadata();
                if (stream != null) {
                    IIOMetadataNode screen = child((IIOMetadataNode) stream.getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
                    if (screen != null) {
                        sw = intAttr(screen, "logicalScreenWidth", -1);
                        sh = intAttr(screen, "logicalScreenHeight", -1);
                    }
                }
                if (sw <= 0 || sh <= 0) {
                    sw = reader.getWidth(0);
                    sh = reader.getHeight(0);
                }
                if (sw <= 0 || sh <= 0 || sw > MAX_DIMENSION || sh > MAX_DIMENSION || (long) sw * sh * 4L > MAX_CANVAS_BYTES) {
                    throw new RuntimeException("invalid GIF dimensions: " + sw + "x" + sh);
                }
                // Limit pamięci (RAM przy dekodowaniu i VRAM) i rozmiaru tekstury: w razie potrzeby mniejsze klatki.
                double scale = Math.min(1.0, Math.sqrt((double) budgetBytes / Math.max(1L, (long) sw * sh * 4L * Math.max(1, count))));
                scale = Math.min(scale, (double) MAX_TEXTURE_DIM / Math.max(sw, sh));
                int ow = Math.max(1, (int) Math.round(sw * scale));
                int oh = Math.max(1, (int) Math.round(sh * scale));

                BufferedImage canvas = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = canvas.createGraphics();
                BufferedImage scaled = scale < 1.0 ? new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB) : null;
                try {
                    for (int i = 0; i < count; i++) {
                        BufferedImage img;
                        IIOMetadataNode meta;
                        try {
                            // Wymiary klatki z jej własnego nagłówka – sprawdzone przed rezerwacją pamięci.
                            int fw = reader.getWidth(i), fh = reader.getHeight(i);
                            if (fw <= 0 || fh <= 0 || fw > MAX_DIMENSION || fh > MAX_DIMENSION
                                    || (long) fw * fh * 4L > MAX_CANVAS_BYTES) {
                                throw new IOException("invalid GIF frame dimensions: " + fw + "x" + fh);
                            }
                            img = reader.read(i);
                            meta = (IIOMetadataNode) reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                        } catch (IOException | RuntimeException e) {
                            // Uszkodzona dalsza część pliku – zostają klatki odczytane do tej pory.
                            if (frames.isEmpty()) throw e;
                            MediaDisplay.LOGGER.warn("GIF {}: klatka {} nieczytelna, animacja skrócona", file.getFileName(), i);
                            break;
                        }
                        IIOMetadataNode desc = child(meta, "ImageDescriptor");
                        IIOMetadataNode gce = child(meta, "GraphicControlExtension");
                        int x = desc == null ? 0 : intAttr(desc, "imageLeftPosition", 0);
                        int y = desc == null ? 0 : intAttr(desc, "imageTopPosition", 0);
                        int delayCs = gce == null ? 0 : intAttr(gce, "delayTime", 0);
                        String disposal = gce == null ? "none" : gce.getAttribute("disposalMethod");

                        BufferedImage previous = "restoreToPrevious".equals(disposal) ? copy(canvas) : null;
                        g.setComposite(AlphaComposite.SrcOver);
                        g.drawImage(img, x, y, null);
                        frames.add(toNative(scaled != null ? scaleInto(canvas, scaled) : canvas));
                        delays.add(delayCs <= 1 ? DEFAULT_DELAY_MS : delayCs * 10);

                        if ("restoreToBackgroundColor".equals(disposal)) {
                            g.setComposite(AlphaComposite.Clear);
                            g.fillRect(x, y, img.getWidth(), img.getHeight());
                        } else if (previous != null) {
                            g.setComposite(AlphaComposite.Src);
                            g.drawImage(previous, 0, 0, null);
                        }
                    }
                } finally {
                    g.dispose();
                    reader.dispose();
                }
            } catch (IOException | RuntimeException e) {
                for (NativeImage img : frames) img.close();
                throw new RuntimeException(e);
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        int[] ends = new int[delays.size()];
        int t = 0;
        for (int i = 0; i < ends.length; i++) {
            t += delays.get(i);
            ends[i] = t;
        }
        return new Decoded(frames, ends);
    }

    private static IIOMetadataNode child(IIOMetadataNode node, String name) {
        if (node == null) return null;
        NodeList list = node.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            Node n = list.item(i);
            if (name.equals(n.getNodeName())) return (IIOMetadataNode) n;
        }
        return null;
    }

    private static int intAttr(IIOMetadataNode node, String name, int fallback) {
        try {
            return Integer.parseInt(node.getAttribute(name));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static BufferedImage scaleInto(BufferedImage src, BufferedImage dst) {
        Graphics2D g = dst.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, dst.getWidth(), dst.getHeight(), null);
        g.dispose();
        return dst;
    }

    /** BufferedImage (ARGB) → NativeImage (ABGR). */
    static NativeImage toNative(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        NativeImage out = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        try {
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int c = argb[row + x];
                    int a = (c >>> 24) & 0xFF, r = (c >> 16) & 0xFF, gg = (c >> 8) & 0xFF, b = c & 0xFF;
                    out.setPixelRGBA(x, y, (a << 24) | (b << 16) | (gg << 8) | r);
                }
            }
            return out;
        } catch (Throwable t) {
            out.close();
            throw t;
        }
    }
}
