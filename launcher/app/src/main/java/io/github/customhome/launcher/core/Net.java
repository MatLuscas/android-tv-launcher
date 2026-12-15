package io.github.customhome.launcher.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The launcher's only way to the world outside the TV: weather, photos, the waste calendar, Home Assistant and the
 * speed test all go through here. All of it blocks: call off the main thread.
 */
public final class Net {
    private static final Transport TRANSPORT = new HttpTransport();

    private Net() {}

    /** The answer as a stream, which the caller closes; an IOException when there is none. */
    public static InputStream open(Transport.Request r) throws IOException {
        return TRANSPORT.open(r);
    }

    public static byte[] get(String url) throws IOException {
        // Some sites answer browsers only.
        return readAll(open(new Transport.Request("GET", url).timeouts(10_000, 15_000)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android TV) TvHome")));
    }

    public static String text(String url) throws IOException {
        return new String(get(url), StandardCharsets.UTF_8);
    }

    /** Everything left in the stream, which it then closes. */
    public static byte[] readAll(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = src.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
