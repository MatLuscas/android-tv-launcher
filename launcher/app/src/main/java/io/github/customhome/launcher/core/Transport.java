package io.github.customhome.launcher.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.net.ssl.SSLSocketFactory;

/** Answers the launcher's requests (HttpTransport). */
public interface Transport {
    /** The body of a successful answer; anything else is an IOException. Blocks. */
    InputStream open(Request r) throws IOException;

    final class Request {
        public final String method, url;
        public final Map<String, String> headers = new LinkedHashMap<>();
        /** Null without a body. */
        public String body;
        /** Null for the certificates Android trusts anyway. */
        public SSLSocketFactory tls;
        public int connectMs = 5000, readMs = 5000;

        public Request(String method, String url) {
            this.method = method;
            this.url = url;
        }

        public Request header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        public Request body(String text) {
            body = text;
            return this;
        }

        public Request tls(SSLSocketFactory factory) {
            tls = factory;
            return this;
        }

        public Request timeouts(int connect, int read) {
            connectMs = connect;
            readMs = read;
            return this;
        }
    }
}
