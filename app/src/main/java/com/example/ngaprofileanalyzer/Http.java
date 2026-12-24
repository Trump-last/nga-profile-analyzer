package com.example.ngaprofileanalyzer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Http {
    private static final Pattern CHARSET = Pattern.compile("(?i)charset=([^;\\s]+)");

    private Http() {
    }

    static Response request(String method, String url, Map<String, String> headers, byte[] body,
                            int maxBytes, int readTimeoutMillis) throws IOException {
        URL target = new URL(url);
        if (!"https".equalsIgnoreCase(target.getProtocol())
                && !"http".equalsIgnoreCase(target.getProtocol())) {
            throw new IOException("仅支持 HTTP 或 HTTPS 地址");
        }
        HttpURLConnection connection = (HttpURLConnection) target.openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(readTimeoutMillis);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept-Encoding", "identity");
            for (Map.Entry<String, String> header : headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            byte[] responseBody = stream == null ? new byte[0] : readLimited(stream, maxBytes);
            return new Response(status, connection.getContentType(), responseBody, connection.getHeaderFields());
        } finally {
            connection.disconnect();
        }
    }

    static Response get(String url, Map<String, String> headers, int maxBytes) throws IOException {
        return request("GET", url, headers, null, maxBytes, 45_000);
    }

    static Map<String, String> noHeaders() {
        return Collections.emptyMap();
    }

    private static byte[] readLimited(InputStream input, int maxBytes) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) {
                    throw new IOException("服务返回内容过大");
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    static final class Response {
        final int status;
        final String contentType;
        final byte[] body;
        private final Map<String, List<String>> headers;

        Response(int status, String contentType, byte[] body, Map<String, List<String>> headers) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
            this.headers = headers == null ? Collections.emptyMap() : headers;
        }

        String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                        && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
            return null;
        }

        String text(Charset fallback) {
            Charset charset = fallback;
            if (contentType != null) {
                Matcher matcher = CHARSET.matcher(contentType);
                if (matcher.find()) {
                    try {
                        charset = Charset.forName(matcher.group(1).replace("\"", ""));
                    } catch (Exception ignored) {
                        charset = fallback;
                    }
                }
            }
            return new String(body, charset == null ? StandardCharsets.UTF_8 : charset);
        }

        String utf8() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }
}
