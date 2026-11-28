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
import java.util.ArrayList;
import java.util.List;

/**
 * CTRL+V w edytorze i bibliotece: link, ścieżki albo pliki skopiowane w Eksploratorze (wszystkie naraz; GIF zachowuje
 * animację) albo bitmapa ze schowka (np. zrzut ekranu – zawsze pojedyncza klatka, zapisywana jako PNG).
 */
final class ClipboardImport {
    sealed interface Result permits Url, FileList, Bitmap, Nothing {}

    record Url(String url) implements Result {}

    record FileList(List<Path> paths) implements Result {}

    record Bitmap(byte[] png) implements Result {}

    record Nothing() implements Result {}

    private ClipboardImport() {}

    static Result read() {
        String text = Minecraft.getInstance().keyboardHandler.getClipboard();
        if (text != null && !text.isBlank()) {
            List<String> lines = new ArrayList<>();
            for (String line : text.split("\\R")) {
                line = unquote(line.trim());
                if (!line.isEmpty()) lines.add(line);
            }
            if (!lines.isEmpty()) {
                String first = lines.get(0);
                if (first.startsWith("http://") || first.startsWith("https://")) return new Url(first);
                List<Path> paths = new ArrayList<>();
                for (String line : lines) {
                    Path path = asPath(line);
                    if (path != null) paths.add(path);
                }
                if (!paths.isEmpty()) return new FileList(paths);
            }
        }
        List<Path> copied = WinClipboard.files(); // pliki skopiowane w Eksploratorze Windows (CTRL+C)
        if (!copied.isEmpty()) return new FileList(copied);
        return readAwt();
    }

    private static String unquote(String s) {
        return s.length() > 1 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }

    private static Path asPath(String text) {
        if (text.isEmpty()) return null;
        try {
            Path p = text.startsWith("file:") ? Path.of(URI.create(text)) : Path.of(text);
            return p.isAbsolute() && Files.exists(p) ? p : null; // tylko pełne ścieżki – zwykły tekst nie jest plikiem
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
                    List<Path> paths = new ArrayList<>();
                    for (Object o : files) {
                        if (o instanceof File f && f.exists()) paths.add(f.toPath());
                    }
                    if (!paths.isEmpty()) return new FileList(paths);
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
