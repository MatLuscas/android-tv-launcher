package io.github.customhome.launcher.core;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

/** Requests over the network: the only class that opens a connection. */
public final class HttpTransport implements Transport {
    @Override
    public InputStream open(Request r) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(r.url).openConnection();
        if (r.tls != null && c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(r.tls);
        c.setConnectTimeout(r.connectMs);
        c.setReadTimeout(r.readMs);
        c.setRequestMethod(r.method);
        for (Map.Entry<String, String> h : r.headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
        try {
            if (r.body != null) {
                c.setDoOutput(true);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(r.body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new IOException("HTTP " + code);
            return new Body(c);
        } catch (IOException e) {
            c.disconnect();
            throw e;
        }
    }

    /** Read to its end, the connection stays open for the next request; left early (the speed test), it is cut. */
    private static final class Body extends FilterInputStream {
        private final HttpURLConnection connection;
        private boolean finished;

        Body(HttpURLConnection c) throws IOException {
            super(c.getInputStream());
            connection = c;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b < 0) finished = true;
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = super.read(buf, off, len);
            if (n < 0) finished = true;
            return n;
        }

        @Override
        public void close() throws IOException {
            if (!finished) connection.disconnect();
            super.close();
        }
    }
}
