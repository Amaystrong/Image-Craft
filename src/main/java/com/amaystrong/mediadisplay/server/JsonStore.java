package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.util.MediaFiles;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Pliki JSON serwera (spis biblioteki, presety) odporne na uszkodzenie: przed każdym zapisem poprzednia wersja
 * zostaje jako {@code *.bak}, a pliku, którego nie udało się w całości odczytać, nigdy nie zastępuje się bez śladu –
 * jego kopia zostaje jako {@code *.uszkodzony-<data>}.
 */
final class JsonStore {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** @param damaged pliku głównego nie dało się odczytać (dane z kopii albo brak danych) */
    record Loaded(@Nullable JsonObject root, boolean damaged) {}

    private JsonStore() {}

    static Path backupOf(Path file) {
        return file.resolveSibling(file.getFileName() + ".bak");
    }

    /** Czyta plik, a gdy jest uszkodzony – kopię zapasową. {@code array} to nazwa wymaganej listy wpisów. */
    static Loaded read(Path file, String array) {
        boolean damaged = false;
        if (Files.isRegularFile(file)) {
            try {
                return new Loaded(parse(file, array), false);
            } catch (IOException | RuntimeException ex) {
                damaged = true;
                MediaDisplay.LOGGER.error("Plik {} jest uszkodzony – proba odczytu kopii zapasowej", file, ex);
                setAsideDamaged(file, true); // znika spod właściwej nazwy, więc nie nadpisze dobrej kopii zapasowej
            }
        }
        Path backup = backupOf(file);
        if (Files.isRegularFile(backup)) {
            try {
                JsonObject root = parse(backup, array);
                MediaDisplay.LOGGER.warn("Wczytano kopie zapasowa {}", backup);
                return new Loaded(root, true);
            } catch (IOException | RuntimeException ex) {
                damaged = true;
                MediaDisplay.LOGGER.error("Kopia zapasowa {} tez jest uszkodzona", backup, ex);
            }
        }
        return new Loaded(null, damaged);
    }

    private static JsonObject parse(Path file, String array) throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        if (!root.has(array) || !root.get(array).isJsonArray()) throw new IOException("missing list: " + array);
        return root;
    }

    /** Odkłada kopię pliku z nieczytelną zawartością, zanim następny zapis go zastąpi. */
    static void keepDamaged(Path file) {
        setAsideDamaged(file, false);
    }

    private static void setAsideDamaged(Path file, boolean move) {
        if (!Files.isRegularFile(file)) return;
        Path copy = file.resolveSibling(file.getFileName() + ".uszkodzony-" + LocalDateTime.now().format(STAMP));
        try {
            if (move) Files.move(file, copy, StandardCopyOption.REPLACE_EXISTING);
            else Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            MediaDisplay.LOGGER.warn("Kopia uszkodzonego pliku: {}", copy);
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie zachowac kopii uszkodzonego pliku {}", file, ex);
        }
    }

    /** Zapis w całości albo wcale; poprzednia wersja zostaje jako {@code *.bak}. */
    static void write(Path file, String json) throws IOException {
        Files.createDirectories(file.getParent());
        if (Files.isRegularFile(file)) {
            Path backup = backupOf(file);
            Path tmp = backup.resolveSibling(backup.getFileName() + ".tmp");
            Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING);
            moveInto(tmp, backup);
        }
        writeAtomic(file, json.getBytes(StandardCharsets.UTF_8));
    }

    static void writeAtomic(Path target, byte[] data) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        moveInto(tmp, target);
    }

    private static void moveInto(Path tmp, Path target) throws IOException {
        MediaFiles.prepareReplace(target);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
