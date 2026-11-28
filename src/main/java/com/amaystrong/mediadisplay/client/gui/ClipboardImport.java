package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplay;
import net.minecraft.client.Minecraft;

import javax.imageio.ImageIO;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * CTRL+V w edytorze: link, ścieżka lub skopiowany plik (GIF zachowuje animację) albo bitmapa
 * ze schowka (np. zrzut ekranu – zawsze pojedyncza klatka, zapisywana jako PNG).
 */
final class ClipboardImport {
    sealed interface Result permits Url, FileRef, Bitmap, Nothing {}

    record Url(String url) implements Result {}

    record FileRef(Path path) implements Result {}

    record Bitmap(byte[] png) implements Result {}

    record Nothing() implements Result {}

    private ClipboardImport() {}

    static Result read() {
        String text = Minecraft.getInstance().keyboardHandler.getClipboard();
        if (text != null) {
            text = text.trim();
            int nl = text.indexOf('\n');
            if (nl > 0) text = text.substring(0, nl).trim();
            if (text.length() > 1 && text.startsWith("\"") && text.endsWith("\"")) text = text.substring(1, text.length() - 1);
            if (text.startsWith("http://") || text.startsWith("https://")) return new Url(text);
            Path path = asPath(text);
            if (path != null) return new FileRef(path);
        }
        return readAwt();
    }

    private static Path asPath(String text) {
        if (text.isEmpty()) return null;
        try {
            Path p = text.startsWith("file:") ? Path.of(URI.create(text)) : Path.of(text);
            return Files.isRegularFile(p) ? p : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Schowek systemowy przez AWT: skopiowane pliki i obrazy. Niedostępny w trybie bez okien (np. macOS). */
    private static Result readAwt() {
        try {
            if (GraphicsEnvironment.isHeadless()) return new Nothing();
            Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (cb.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                Object data = cb.getData(DataFlavor.javaFileListFlavor);
                if (data instanceof List<?> files) {
                    for (Object o : files) {
                        if (o instanceof File f && f.isFile()) return new FileRef(f.toPath());
                    }
                }
            }
            if (cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                Object data = cb.getData(DataFlavor.imageFlavor);
                if (data instanceof Image img) {
                    BufferedImage bi = toBuffered(img);
                    if (bi != null) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        ImageIO.write(bi, "png", out);
                        return new Bitmap(out.toByteArray());
                    }
                }
            }
        } catch (Throwable t) {
            MediaDisplay.LOGGER.debug("Schowek AWT niedostepny: {}", t.toString());
        }
        return new Nothing();
    }

    private static BufferedImage toBuffered(Image img) {
        if (img instanceof BufferedImage bi) return bi;
        int w = img.getWidth(null);
        int h = img.getHeight(null);
        if (w <= 0 || h <= 0) return null;
        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var g = bi.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return bi;
    }
}
