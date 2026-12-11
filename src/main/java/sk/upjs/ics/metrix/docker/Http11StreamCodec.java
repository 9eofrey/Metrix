package sk.upjs.ics.metrix.docker;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class Http11StreamCodec {

    private Http11StreamCodec() {
    }

    static byte[] buildGetRequest(String pathAndQuery, String hostHeader) {
        String safePath = (pathAndQuery == null || pathAndQuery.isBlank()) ? "/_ping" : pathAndQuery;
        String safeHost = (hostHeader == null || hostHeader.isBlank()) ? "docker" : hostHeader;
        String raw = "GET " + safePath + " HTTP/1.1\r\n" +
                "Host: " + safeHost + "\r\n" +
                "User-Agent: MetriX/1.0\r\n" +
                "Accept: application/json\r\n" +
                "Connection: close\r\n\r\n";
        return raw.getBytes(StandardCharsets.UTF_8);
    }

    static DockerHttpResponse readResponse(InputStream in) throws IOException {
        String statusLine = readLineCrlf(in);
        if (statusLine == null) {
            throw new EOFException("Empty HTTP response from Docker daemon");
        }
        int statusCode = parseStatusCode(statusLine);

        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLineCrlf(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                headers.put(name, value);
            }
        }

        byte[] bodyBytes;
        String transferEncoding = headers.getOrDefault("transfer-encoding", "").toLowerCase(Locale.ROOT);
        if (transferEncoding.contains("chunked")) {
            bodyBytes = readChunkedBody(in);
        } else if (headers.containsKey("content-length")) {
            long contentLength = Long.parseLong(headers.get("content-length").trim());
            if (contentLength < 0 || contentLength > Integer.MAX_VALUE) {
                throw new IOException("Invalid Content-Length: " + contentLength);
            }
            bodyBytes = readExactBytes(in, (int) contentLength);
        } else {
            bodyBytes = in.readAllBytes();
        }

        return new DockerHttpResponse(statusCode, new String(bodyBytes, StandardCharsets.UTF_8));
    }

    private static int parseStatusCode(String statusLine) throws IOException {
        String[] parts = statusLine.trim().split("\\s+");
        if (parts.length < 2 || !parts[0].startsWith("HTTP/")) {
            throw new IOException("Invalid HTTP status line: " + statusLine);
        }
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid HTTP status code in line: " + statusLine, e);
        }
    }

    private static byte[] readChunkedBody(InputStream in) throws IOException {
        var out = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readLineCrlf(in);
            if (sizeLine == null) {
                throw new EOFException("Unexpected EOF while reading chunked HTTP body");
            }
            int semiIdx = sizeLine.indexOf(';');
            String hexSize = (semiIdx >= 0 ? sizeLine.substring(0, semiIdx) : sizeLine).trim();
            if (hexSize.isEmpty()) {
                continue;
            }
            int chunkSize;
            try {
                chunkSize = Integer.parseInt(hexSize, 16);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid chunk size: " + sizeLine, e);
            }
            if (chunkSize == 0) {
                // Consume trailing headers/CRLF
                while ((sizeLine = readLineCrlf(in)) != null && !sizeLine.isEmpty()) {
                    // ignore trailers
                }
                break;
            }
            byte[] chunk = readExactBytes(in, chunkSize);
            out.write(chunk);
           String trailing= readLineCrlf(in);
            if (trailing == null) {
                throw new EOFException("Unexpected EOF after chunk data");
            }
            if (!trailing.isEmpty()) {
                throw new IOException("Expected CRLF after chunk data, got: " + trailing);
            }// trailing CRLF after chunk data
        }
        return out.toByteArray();
    }

    private static byte[] readExactBytes(InputStream in, int length) throws IOException {
        byte[] buf = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(buf, offset, length - offset);
            if (read < 0) {
                throw new EOFException("Expected " + length + " bytes, got " + offset);
            }
            offset += read;
        }
        return buf;
    }

    private static String readLineCrlf(InputStream in) throws IOException {
        var lineBytes = new ByteArrayOutputStream();
        int b;
        boolean seenAny = false;
        while ((b = in.read()) != -1) {
            seenAny = true;
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                lineBytes.write(b);
            }
        }
        if (!seenAny && lineBytes.size() == 0) {
            return null;
        }
        return lineBytes.toString(StandardCharsets.UTF_8);
    }
}