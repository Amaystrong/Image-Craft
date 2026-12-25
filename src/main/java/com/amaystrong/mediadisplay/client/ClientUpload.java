package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.client.gui.StatusLine;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaException;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.media.MediaProbe;
import com.amaystrong.mediadisplay.media.MetadataCleaner;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.UploadBeginPacket;
import com.amaystrong.mediadisplay.network.UploadChunkPacket;
import com.amaystrong.mediadisplay.network.UploadResultPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Przesyłanie plików z dysku lub ze schowka na serwer przez połączenie gry, kawałkami po 30 KB, kilka na tick.
 * Wiele plików naraz trafia do kolejki: pliki są czytane w tle i wysyłane po jednym – następny dopiero po wyniku
 * poprzedniego z serwera. Pliki, które już są w bibliotece, nie są wysyłane drugi raz.
 */
public final class ClientUpload {
    private static final int CHUNKS_PER_TICK = 4;
    /** Czas na odpowiedź serwera po wysłaniu ostatniego kawałka (sprawdzenie i zapis dużego GIF-a). */
    private static final long RESULT_TIMEOUT_MS = 90_000;
    /** Minimalny odstęp między początkami przesyłania (limit tempa serwera). */
    private static final long MIN_BEGIN_GAP_MS = 120;
    private static final Set<String> EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif");
    private static final ExecutorService READER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MediaDisplay-Upload");
        t.setDaemon(true);
        return t;
    });

    private sealed interface Source permits FileSource, BytesSource {
        String name();
    }

    private record FileSource(Path path) implements Source {
        @Override
        public String name() {
            Path n = path.getFileName();
            return n == null ? path.toString() : n.toString();
        }
    }

    private record BytesSource(byte[] bytes, String name) implements Source {}

    /** Plik przeczytany i sprawdzony w tle; error != null – nie nadaje się do wysłania. */
    private record Prepared(String name, byte[] data, String sha, @Nullable Component error) {
        static Prepared failed(String name, Component error) {
            return new Prepared(name, new byte[0], "", error);
        }
    }

    private enum Phase { IDLE, READING, SENDING, WAITING, RETRY_WAIT }

    private static final ArrayDeque<Source> QUEUE = new ArrayDeque<>();
    private static Phase phase = Phase.IDLE;
    private static int nextUploadId = 1;
    private static int uploadId;
    private static int readToken;
    @Nullable
    private static Prepared current;
    private static int sent;
    private static long deadline;
    private static long lastBeginMs;
    @Nullable
    private static Component retryReason;

    // Bieżący import (jeden plik albo wiele naraz).
    private static int batchSerial;
    private static boolean continuation;
    private static int total;
    private static int done;
    private static int imported;
    private static int existing;
    private static int failed;
    /** Gotowe materiały bieżącego importu, w kolejności plików. */
    private static final List<String> RESULTS = new ArrayList<>();

    private ClientUpload() {}

    // ================================================================== kolejka

    /**
     * Dodaje pliki do importu (foldery – obrazy leżące bezpośrednio w nich). Ponad limit serwera – tylko pierwsze.
     *
     * @return numer importu (do śledzenia wyniku) albo 0, gdy nie ma czego wysłać
     */
    public static int enqueueFiles(List<Path> paths) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || paths.isEmpty()) return 0;
        LinkedHashSet<Path> files = new LinkedHashSet<>();
        for (Path p : paths) {
            Path abs;
            try {
                abs = p.toAbsolutePath().normalize();
            } catch (Exception e) {
                continue;
            }
            if (Files.isDirectory(abs)) {
                files.addAll(imagesIn(abs));
            } else {
                files.add(abs);
            }
        }
        if (files.isEmpty()) {
            say(Component.translatable("error.mediadisplay.no_images"), false);
            return 0;
        }
        List<Path> list = new ArrayList<>(files);
        int room = MediaDisplayConfig.maxFilesPerImport() - (busy() ? total - done : 0);
        if (list.size() > room) {
            say(Component.translatable("message.mediadisplay.batch_limit", list.size(), Math.max(0, room)).withStyle(ChatFormatting.GOLD), false);
            list = list.subList(0, Math.max(0, room));
            if (list.isEmpty()) return 0;
        }
        List<Source> sources = new ArrayList<>(list.size());
        for (Path p : list) sources.add(new FileSource(p));
        return enqueue(sources);
    }

    /** Obraz ze schowka (bitmapa zapisana jako PNG). */
    public static int enqueueBytes(byte[] bytes, String name) {
        if (Minecraft.getInstance().player == null) return 0;
        return enqueue(List.of(new BytesSource(bytes, name)));
    }

    private static int enqueue(List<Source> sources) {
        if (!busy()) {
            batchSerial++;
            continuation = false;
            total = done = imported = existing = failed = 0;
            RESULTS.clear();
        } else if (!sources.isEmpty()) {
            say(Component.translatable("message.mediadisplay.batch_queued", sources.size()), true);
        }
        QUEUE.addAll(sources);
        total += sources.size();
        return batchSerial;
    }

    private static List<Path> imagesIn(Path dir) {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                int dot = n.lastIndexOf('.');
                if (dot < 0 || !EXTENSIONS.contains(n.substring(dot + 1).toLowerCase(Locale.ROOT))) continue;
                if (Files.isRegularFile(p)) out.add(p);
            }
        } catch (IOException | SecurityException e) {
            MediaDisplay.LOGGER.debug("Nie udalo sie odczytac folderu {}: {}", dir, e.toString());
        }
        out.sort(null);
        return out;
    }

    // ================================================================== stan (dla okien)

    public static boolean busy() {
        return phase != Phase.IDLE || !QUEUE.isEmpty();
    }

    /** Import o tym numerze jeszcze trwa. */
    public static boolean active(int serial) {
        return serial == batchSerial && busy();
    }

    /** Pierwszy materiał gotowy w imporcie o tym numerze (dodany albo już obecny w bibliotece). */
    @Nullable
    public static String firstResult(int serial) {
        return serial == batchSerial && !RESULTS.isEmpty() ? RESULTS.get(0) : null;
    }

    /** Wszystkie materiały gotowe dotąd w imporcie o tym numerze. */
    public static List<String> results(int serial) {
        return serial == batchSerial ? RESULTS : List.of();
    }

    /** Postęp bieżącego pliku 0..1. */
    public static float progress() {
        Prepared p = current;
        if (p == null || phase != Phase.SENDING || p.data.length == 0) return phase == Phase.WAITING ? 1f : 0f;
        return (float) sent / p.data.length;
    }

    /** Tekst stopki okien MediaDisplay albo null, gdy nic nie jest przesyłane. */
    @Nullable
    public static Component statusText() {
        if (!busy()) return null;
        if (phase == Phase.RETRY_WAIT && retryReason != null) return retryReason;
        int percent = Math.round(progress() * 100);
        if (total > 1) return Component.translatable("gui.mediadisplay.uploading_batch", Math.min(done + 1, total), total, percent);
        return Component.translatable("gui.mediadisplay.uploading", percent);
    }

    // ================================================================== przebieg

    public static void tick() {
        if (!busy()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) {
            reset();
            return;
        }
        long now = Util.getMillis();
        switch (phase) {
            case IDLE -> startNext();
            case SENDING -> sendChunks(now);
            case WAITING -> {
                if (now > deadline) fileFailed(current != null ? current.name : "?", Component.translatable("error.mediadisplay.upload_timeout"));
            }
            case RETRY_WAIT -> {
                if (now >= deadline) begin();
            }
            default -> {}
        }
    }

    private static void startNext() {
        Source source = QUEUE.poll();
        if (source == null) return;
        phase = Phase.READING;
        int token = ++readToken;
        long max = MediaDisplayConfig.maxFileSizeBytes();
        CompletableFuture.supplyAsync(() -> prepare(source, max), READER)
                .whenCompleteAsync((prepared, err) -> {
                    if (token != readToken || phase != Phase.READING) return; // przerwane (wyjście z serwera)
                    if (err != null || prepared == null) {
                        fileFailed(source.name(), Component.translatable("error.mediadisplay.file_not_found", source.name()));
                    } else {
                        onPrepared(prepared);
                    }
                }, Minecraft.getInstance());
    }

    /** Wątek w tle: odczyt, rozmiar, format, skrót. */
    private static Prepared prepare(Source source, long maxBytes) {
        String name = source.name();
        byte[] bytes;
        if (source instanceof FileSource f) {
            try {
                if (!Files.isRegularFile(f.path())) {
                    return Prepared.failed(name, Component.translatable("error.mediadisplay.file_not_found", f.path().toString()));
                }
                if (Files.size(f.path()) > maxBytes) return Prepared.failed(name, tooLarge());
                bytes = Files.readAllBytes(f.path());
            } catch (IOException | SecurityException e) {
                return Prepared.failed(name, Component.translatable("error.mediadisplay.file_not_found", f.path().toString()));
            }
        } else {
            bytes = ((BytesSource) source).bytes();
        }
        if (bytes.length > maxBytes) return Prepared.failed(name, tooLarge());
        if (MediaFormat.detect(bytes) == null) return Prepared.failed(name, Component.translatable("error.mediadisplay.unsupported"));
        try {
            bytes = MetadataCleaner.clean(bytes); // GPS i inne metadane nie opuszczają komputera; obrót zdjęcia zostaje
        } catch (MediaException e) {
            return Prepared.failed(name, Component.translatable(e.translationKey(), e.args()));
        }
        if (bytes.length > maxBytes) return Prepared.failed(name, tooLarge());
        return new Prepared(name, bytes, MediaProbe.sha256(bytes), null);
    }

    private static Component tooLarge() {
        return Component.translatable("error.mediadisplay.too_large", MediaDisplayConfig.maxFileSizeBytes() / (1024 * 1024));
    }

    private static void onPrepared(Prepared p) {
        if (p.error != null) {
            fileFailed(p.name, p.error);
            return;
        }
        MediaEntry known = ClientCatalog.get(p.sha);
        if (known != null) { // ten sam plik już jest – nie przesyłamy drugi raz
            existing++;
            if (total <= 1) say(Component.translatable("message.mediadisplay.already_in_library", known.name()), true);
            fileDone(p.sha);
            return;
        }
        current = p;
        begin();
    }

    private static void begin() {
        Prepared p = current;
        if (p == null) {
            next();
            return;
        }
        long now = Util.getMillis();
        if (now - lastBeginMs < MIN_BEGIN_GAP_MS) {
            phase = Phase.RETRY_WAIT;
            deadline = lastBeginMs + MIN_BEGIN_GAP_MS;
            return;
        }
        lastBeginMs = now;
        retryReason = null;
        uploadId = nextUploadId++;
        sent = 0;
        phase = Phase.SENDING;
        ModNetwork.CHANNEL.sendToServer(new UploadBeginPacket(uploadId, p.name, p.data.length, continuation));
        if (total > 1) {
            overlay(Component.translatable("message.mediadisplay.uploading_batch", Math.min(done + 1, total), total, p.name));
        } else {
            say(Component.translatable("message.mediadisplay.uploading", p.name), true);
        }
        sendChunks(now);
    }

    private static void sendChunks(long now) {
        Prepared p = current;
        if (p == null) {
            next();
            return;
        }
        for (int i = 0; i < CHUNKS_PER_TICK && sent < p.data.length; i++) {
            int len = Math.min(UploadChunkPacket.MAX_CHUNK, p.data.length - sent);
            ModNetwork.CHANNEL.sendToServer(new UploadChunkPacket(uploadId, sent, Arrays.copyOfRange(p.data, sent, sent + len)));
            sent += len;
        }
        if (sent >= p.data.length) {
            phase = Phase.WAITING;
            deadline = now + RESULT_TIMEOUT_MS;
        }
    }

    /** Wynik z serwera dla przesłanego pliku. */
    public static void onResult(int id, int status, String mediaId, @Nullable Component message, int retryAfterSec) {
        Prepared p = current;
        if (p == null || id != uploadId || (phase != Phase.SENDING && phase != Phase.WAITING)) return;
        if (status == UploadResultPacket.RETRY) { // limit tempa / odstęp między importami – ten sam plik za chwilę
            phase = Phase.RETRY_WAIT;
            deadline = Util.getMillis() + Math.max(1, retryAfterSec) * 1000L;
            retryReason = message;
            return;
        }
        continuation = true;
        if (status == UploadResultPacket.OK && !mediaId.isEmpty()) {
            imported++;
            if (total <= 1) {
                MediaEntry e = ClientCatalog.get(mediaId);
                if (e != null) {
                    say(Component.translatable("message.mediadisplay.imported", e.name(), e.format().displayName, e.resolution())
                            .withStyle(ChatFormatting.GREEN), false);
                }
            }
            fileDone(mediaId);
        } else {
            fileFailed(p.name, message != null ? message : Component.literal("?"));
        }
    }

    private static void fileDone(String mediaId) {
        RESULTS.add(mediaId);
        done++;
        next();
    }

    private static void fileFailed(String name, Component reason) {
        failed++;
        done++;
        if (total <= 1) {
            say(Component.translatable("error.mediadisplay.import_failed", reason).withStyle(ChatFormatting.RED), false);
        } else {
            chat(Component.translatable("error.mediadisplay.batch_file_failed", name, reason).withStyle(ChatFormatting.RED));
        }
        next();
    }

    private static void next() {
        current = null;
        phase = Phase.IDLE;
        retryReason = null;
        if (!QUEUE.isEmpty()) return;
        if (total > 1) {
            Component summary = Component.translatable("message.mediadisplay.batch_done", imported, existing, failed)
                    .withStyle(failed > 0 ? ChatFormatting.GOLD : ChatFormatting.GREEN);
            chat(summary);
            StatusLine.post(summary, failed > 0 ? StatusLine.C_ERROR : StatusLine.C_OK);
        }
    }

    /** Wyjście z serwera – kolejka przepada. */
    public static void reset() {
        QUEUE.clear();
        current = null;
        phase = Phase.IDLE;
        retryReason = null;
        readToken++;
    }

    // ================================================================== komunikaty

    /** Komunikat w czacie/pasku akcji i w linii stanu okien MediaDisplay. */
    private static void say(Component message, boolean overlay) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(message, overlay);
        StatusLine.post(message);
    }

    private static void chat(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(message, false);
    }

    private static void overlay(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(message, true);
    }
}
