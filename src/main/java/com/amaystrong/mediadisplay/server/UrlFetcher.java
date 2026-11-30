package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaException;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Pobieranie obrazu z bezpośredniego adresu na serwerze, z ochroną przed dostępem do sieci prywatnej,
 * zawieszonymi połączeniami (Slowloris), niebezpiecznymi przekierowaniami i zbyt dużymi plikami.
 */
public final class UrlFetcher {
    private static final int MAX_REDIRECTS = 3;
    /** Czas na odebranie nagłówków odpowiedzi. */
    private static final long HEADERS_TIMEOUT_SECONDS = 30;
    /** Czas na odebranie całej treści (pliku) – po nim połączenie jest zrywane. */
    private static final long BODY_TIMEOUT_SECONDS = 60;
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MediaDisplay-UrlImport");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private UrlFetcher() {}

    /** Import z bezpośredniego adresu (wywoływany przez pakiet z edytora lub biblioteki): pobieranie i walidacja na serwerze. */
    public static void startImport(ServerPlayer player, String url) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        if (!MediaLibrary.canImport(player)) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        int wait = lib.cooldownRemaining(player);
        if (wait > 0) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.cooldown", wait).withStyle(ChatFormatting.RED));
            return;
        }
        lib.markImport(player);
        player.sendSystemMessage(Component.translatable("message.mediadisplay.importing").withStyle(ChatFormatting.GRAY));
        String name = nameFromUrl(url);
        long max = MediaDisplayConfig.maxFileSizeBytes();
        CompletableFuture.supplyAsync(() -> {
            try {
                return fetch(url, max);
            } catch (MediaException e) {
                throw new CompletionException(e);
            }
        }, DOWNLOADS).thenCompose(bytes -> lib.importBytes(bytes, name, player.getUUID(), player.getGameProfile().getName()))
                .whenCompleteAsync((entry, err) -> report(player, entry, err), player.server);
    }

    private static void report(ServerPlayer player, MediaEntry entry, Throwable err) {
        if (err != null) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.import_failed", MediaLibrary.failureReason(err)).withStyle(ChatFormatting.RED));
            return;
        }
        player.sendSystemMessage(Component.translatable("message.mediadisplay.imported", entry.name(),
                entry.format().displayName, entry.resolution()).withStyle(ChatFormatting.GREEN));
    }

    private static String nameFromUrl(String url) {
        String s = url.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int slash = s.lastIndexOf('/');
        if (slash >= 0 && slash < s.length() - 1) s = s.substring(slash + 1);
        try {
            s = URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
        }
        return MediaLibrary.cleanName(s);
    }

    public static byte[] fetch(String rawUrl, long maxBytes) throws MediaException {
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException e) {
            throw new MediaException("error.mediadisplay.bad_url");
        }
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            // Adresy z tego sprawdzenia trafiają do pamięci podręcznej DNS Javy (domyślnie 30 s), z której korzysta
            // też HttpClient – podmiana rekordu DNS tuż po sprawdzeniu (DNS rebinding) nie zmienia celu połączenia.
            checkAllowed(uri);
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(HEADERS_TIMEOUT_SECONDS)) // tylko do odebrania nagłówków odpowiedzi
                    .header("User-Agent", "MediaDisplay-Minecraft-Mod")
                    .header("Accept", "image/png,image/jpeg,image/gif,*/*;q=0.5")
                    .GET().build();
            HttpResponse<byte[]> resp;
            try {
                resp = CLIENT.send(req, info -> {
                    // Inna odpowiedź niż 200 (przekierowanie, błąd): treść nie jest potrzebna – połączenie od razu zamykane.
                    if (info.statusCode() != 200) return CappedSubscriber.empty();
                    long declared = info.headers().firstValueAsLong("Content-Length").orElse(-1L);
                    if (declared > maxBytes) {
                        return CappedSubscriber.failing(new MediaException("error.mediadisplay.too_large", maxBytes / (1024 * 1024)));
                    }
                    return CappedSubscriber.limited(maxBytes);
                });
            } catch (HttpTimeoutException e) {
                throw new MediaException("error.mediadisplay.timeout");
            } catch (IOException e) {
                MediaException me = causeOf(e, MediaException.class);
                if (me != null) throw me;
                if (causeOf(e, TimeoutException.class) != null) throw new MediaException("error.mediadisplay.timeout");
                throw new MediaException("error.mediadisplay.download_failed", e.getClass().getSimpleName());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MediaException("error.mediadisplay.download_failed", "interrupted");
            }

            int code = resp.statusCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = resp.headers().firstValue("Location").orElse(null);
                if (location == null) throw new MediaException("error.mediadisplay.http", code);
                try {
                    uri = uri.resolve(new URI(location));
                } catch (URISyntaxException | IllegalArgumentException e) {
                    throw new MediaException("error.mediadisplay.bad_url");
                }
                continue;
            }
            if (code != 200) {
                throw new MediaException("error.mediadisplay.http", code);
            }
            return resp.body();
        }
        throw new MediaException("error.mediadisplay.too_many_redirects");
    }

    private static void checkAllowed(URI uri) throws MediaException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw new MediaException("error.mediadisplay.bad_url");
        String host = uri.getHost();
        if (host == null || host.isEmpty() || uri.getUserInfo() != null) throw new MediaException("error.mediadisplay.bad_url");
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new MediaException("error.mediadisplay.unknown_host", host);
        }
        if (addresses.length == 0) throw new MediaException("error.mediadisplay.unknown_host", host);
        for (InetAddress a : addresses) {
            if (isPrivate(a)) throw new MediaException("error.mediadisplay.private_address");
        }
    }

    static boolean isPrivate(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address && b.length == 4) {
            return isPrivateIpv4(b[0] & 0xFF, b[1] & 0xFF, b[2] & 0xFF, b[3] & 0xFF);
        }
        if (a instanceof Inet6Address && b.length == 16) {
            int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF, b2 = b[2] & 0xFF, b3 = b[3] & 0xFF;
            if ((b0 & 0xFE) == 0xFC) return true;                          // fc00::/7 (Unique Local)
            if (b0 == 0xFE && (b1 & 0xC0) == 0x80) return true;            // fe80::/10 (Link-Local)
            if (b0 == 0x20 && b1 == 0x01) {
                if (b2 == 0x00 && b3 == 0x00) return true;                 // 2001:0000::/32 (Teredo)
                if (b2 == 0x0D && b3 == 0xB8) return true;                 // 2001:db8::/32 (dokumentacja)
            }
            if (b0 == 0x20 && b1 == 0x02) {                                // 2002::/16 (6to4 – osadzony IPv4 w b[2..5])
                return isPrivateIpv4(b2, b3, b[4] & 0xFF, b[5] & 0xFF);
            }
            if (embedsIpv4InTail(b)) {                                     // ::/96, ::ffff:0:0/96, ::ffff:0:0:0/96, NAT64
                return isPrivateIpv4(b[12] & 0xFF, b[13] & 0xFF, b[14] & 0xFF, b[15] & 0xFF);
            }
        }
        return false;
    }

    private static boolean isPrivateIpv4(int b0, int b1, int b2, int b3) {
        return b0 == 0                                                     // 0.0.0.0/8
                || b0 == 10                                                // 10.0.0.0/8
                || (b0 == 100 && (b1 & 0xC0) == 64)                        // 100.64.0.0/10 (CGNAT)
                || b0 == 127                                               // 127.0.0.0/8 (loopback)
                || (b0 == 169 && b1 == 254)                                // 169.254.0.0/16 (link-local / cloud metadata)
                || (b0 == 172 && (b1 & 0xF0) == 16)                        // 172.16.0.0/12
                || (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2))          // 192.0.0.0/24, 192.0.2.0/24
                || (b0 == 192 && b1 == 88 && b2 == 99)                     // 192.88.99.0/24 (6to4 relay)
                || (b0 == 192 && b1 == 168)                                // 192.168.0.0/16
                || (b0 == 198 && (b1 == 18 || b1 == 19))                   // 198.18.0.0/15
                || (b0 == 198 && b1 == 51 && b2 == 100)                    // 198.51.100.0/24
                || (b0 == 203 && b1 == 0 && b2 == 113)                     // 203.0.113.0/24
                || b0 >= 224;                                              // multicast i zarezerwowane (224.0.0.0/3)
    }

    /** Adresy IPv6 z osadzonym adresem IPv4 w ostatnich 32 bitach (mapowane, kompatybilne, tłumaczone i NAT64). */
    private static boolean embedsIpv4InTail(byte[] b) {
        // 64:ff9b::/96 oraz 64:ff9b:1::/48 (NAT64)
        if ((b[0] & 0xFF) == 0x00 && (b[1] & 0xFF) == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B) {
            if ((b[4] == 0 && b[5] == 0 && b[6] == 0 && b[7] == 0 && b[8] == 0 && b[9] == 0 && b[10] == 0 && b[11] == 0)
                    || (b[4] == 0 && b[5] == 1)) {
                return true;
            }
        }
        for (int i = 0; i < 8; i++) if (b[i] != 0) return false;
        // ::/96, ::ffff:0:0/96 lub ::ffff:0:0:0/96
        boolean zeros8to11 = b[8] == 0 && b[9] == 0 && b[10] == 0 && b[11] == 0;
        boolean mapped = b[8] == 0 && b[9] == 0 && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
        boolean translated = (b[8] & 0xFF) == 0xFF && (b[9] & 0xFF) == 0xFF && b[10] == 0 && b[11] == 0;
        return zeros8to11 || mapped || translated;
    }

    /** Pierwsza przyczyna wyjątku danego typu (HttpClient opakowuje błędy z odbioru treści w IOException). */
    @Nullable
    private static <T extends Throwable> T causeOf(Throwable t, Class<T> type) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (type.isInstance(c)) return type.cast(c);
            if (c.getCause() == c) break;
        }
        return null;
    }

    /**
     * Odbiór treści odpowiedzi: twardy limit bajtów i twardy limit czasu całego odbioru (po jego przekroczeniu
     * połączenie jest zrywane – serwer wysyłający dane bardzo powoli nie zablokuje wątku importu).
     */
    private static final class CappedSubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final long maxBytes;
        @Nullable
        private final MediaException failure;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> future = new CompletableFuture<>();
        @Nullable
        private volatile Flow.Subscription subscription;
        private long total;

        private CappedSubscriber(long maxBytes, @Nullable MediaException failure) {
            this.maxBytes = maxBytes;
            this.failure = failure;
        }

        /** Treść niepotrzebna (np. przekierowanie) – pusta, połączenie zamykane od razu. */
        static CappedSubscriber empty() {
            return new CappedSubscriber(0, null);
        }

        /** Odpowiedź odrzucona już po nagłówkach. */
        static CappedSubscriber failing(MediaException failure) {
            return new CappedSubscriber(0, failure);
        }

        static CappedSubscriber limited(long maxBytes) {
            return new CappedSubscriber(maxBytes, null);
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            subscription = s;
            if (failure != null) {
                s.cancel();
                future.completeExceptionally(failure);
                return;
            }
            if (maxBytes <= 0) {
                s.cancel();
                future.complete(new byte[0]);
                return;
            }
            future.orTimeout(BODY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .whenComplete((r, err) -> {
                        if (err != null) s.cancel();
                    });
            s.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (future.isDone()) return;
            for (ByteBuffer buf : items) {
                int rem = buf.remaining();
                total += rem;
                if (total > maxBytes) {
                    Flow.Subscription s = subscription;
                    if (s != null) s.cancel();
                    future.completeExceptionally(new MediaException("error.mediadisplay.too_large", maxBytes / (1024 * 1024)));
                    return;
                }
                byte[] chunk = new byte[rem];
                buf.get(chunk);
                out.writeBytes(chunk);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            future.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            if (!future.isDone()) future.complete(out.toByteArray());
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return future;
        }
    }
}