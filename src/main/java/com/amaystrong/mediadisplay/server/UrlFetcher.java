package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.media.MediaException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;

/**
 * Pobieranie obrazu z bezpośredniego adresu na serwerze, z ochroną przed dostępem do sieci prywatnej,
 * niebezpiecznymi przekierowaniami i zbyt dużymi plikami.
 */
public final class UrlFetcher {
    private static final int MAX_REDIRECTS = 3;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private UrlFetcher() {}

    public static byte[] fetch(String rawUrl, long maxBytes) throws MediaException {
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException e) {
            throw new MediaException("error.mediadisplay.bad_url");
        }
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            checkAllowed(uri);
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "MediaDisplay-Minecraft-Mod")
                    .header("Accept", "image/png,image/jpeg,image/gif,*/*;q=0.5")
                    .GET().build();
            HttpResponse<InputStream> resp;
            try {
                resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            } catch (HttpTimeoutException e) {
                throw new MediaException("error.mediadisplay.timeout");
            } catch (IOException e) {
                throw new MediaException("error.mediadisplay.download_failed", e.getClass().getSimpleName());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MediaException("error.mediadisplay.download_failed", "interrupted");
            }
            int code = resp.statusCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                closeQuietly(resp.body());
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
                closeQuietly(resp.body());
                throw new MediaException("error.mediadisplay.http", code);
            }
            long declared = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (declared > maxBytes) {
                closeQuietly(resp.body());
                throw new MediaException("error.mediadisplay.too_large", maxBytes / (1024 * 1024));
            }
            return readLimited(resp.body(), maxBytes);
        }
        throw new MediaException("error.mediadisplay.too_many_redirects");
    }

    private static byte[] readLimited(InputStream in, long maxBytes) throws MediaException {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) throw new MediaException("error.mediadisplay.too_large", maxBytes / (1024 * 1024));
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new MediaException("error.mediadisplay.download_failed", e.getClass().getSimpleName());
        }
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
        if (a instanceof Inet4Address) {
            int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
            return b0 == 0 || b0 >= 240                    // 0.0.0.0/8, zarezerwowane
                    || (b0 == 100 && (b1 & 0xC0) == 64)    // 100.64.0.0/10 (CGNAT)
                    || (b0 == 192 && b1 == 0 && (b[2] & 0xFF) == 0) // 192.0.0.0/24
                    || (b0 == 198 && (b1 == 18 || b1 == 19));       // 198.18.0.0/15
        }
        if (a instanceof Inet6Address) {
            return (b[0] & 0xFE) == 0xFC; // fc00::/7 (unique local)
        }
        return false;
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
        }
    }
}
