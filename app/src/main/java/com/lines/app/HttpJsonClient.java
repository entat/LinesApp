package com.lines.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Minimal JSON-over-HTTP GET using the built-in HttpURLConnection. No API keys. */
final class HttpJsonClient {

    private HttpJsonClient() {
    }

    static String get(String url) throws ProviderException {
        return get(url, 15_000);
    }

    static String get(String url, int readTimeoutMs) throws ProviderException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(Math.min(5_000, readTimeoutMs));
            connection.setReadTimeout(readTimeoutMs);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "gzip");
            connection.setRequestProperty("User-Agent", "LinesApp (Android)");
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            if ("gzip".equalsIgnoreCase(connection.getContentEncoding())
                    && stream != null) {
                stream = new java.util.zip.GZIPInputStream(stream);
            }
            String body = readAll(stream);
            if (status < 200 || status >= 300) {
                throw new ProviderException("HTTP " + status + " from " + url);
            }
            return body;
        } catch (IOException | RuntimeException e) {
            throw new ProviderException("Network error: " + e.getMessage(), e);
        }
        // No disconnect(): the body was fully read and closed, so the
        // connection returns to the keep-alive pool and the next request
        // to the same host skips the TCP+TLS handshake.
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                sb.append(buffer, 0, read);
            }
        }
        return sb.toString();
    }
}
