package sk.upjs.ics.metrix.docker;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Http11StreamCodecTest {

    @Test
    void buildsValidHttp11GetRequest() {
        byte[] raw = Http11StreamCodec.buildGetRequest("/containers/json?all=true", "docker");
        String request = new String(raw, StandardCharsets.UTF_8);

        assertThat(request).startsWith("GET /containers/json?all=true HTTP/1.1\r\n");
        assertThat(request).contains("Host: docker\r\n");
        assertThat(request).contains("Connection: close\r\n");
        assertThat(request).endsWith("\r\n\r\n");
    }

    @Test
    void readsContentLengthResponse() throws IOException {
        String body = "{\"status\":\"OK\"}";
        String rawResponse = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: " + body.length() + "\r\n\r\n" +
                body;

        DockerHttpResponse resp = Http11StreamCodec.readResponse(
                new ByteArrayInputStream(rawResponse.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.is2xx()).isTrue();
        assertThat(resp.body()).isEqualTo(body);
    }

    @Test
    void readsChunkedTransferEncodingResponse() throws IOException {
        String rawResponse = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "6;ext=1\r\n" +
                "[{\"Id\"\r\n" +
                "8\r\n" +
                ":\"abc\"}]\r\n" +
                "0\r\n\r\n";

        DockerHttpResponse resp = Http11StreamCodec.readResponse(
                new ByteArrayInputStream(rawResponse.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).isEqualTo("[{\"Id\":\"abc\"}]");
    }
    @Test
    void throwsWhenChunkSizeDoesNotMatchTrailingCrlf() {
        String malformed = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "7\r\n" +
                ":\"abc\"}]\r\n" +
                "0\r\n\r\n";

        assertThatThrownBy(() -> Http11StreamCodec.readResponse(
                new ByteArrayInputStream(malformed.getBytes(StandardCharsets.UTF_8))
        )).isInstanceOf(IOException.class);
    }

    @Test
    void throwsOnEmptyStream() {
        assertThatThrownBy(() -> Http11StreamCodec.readResponse(new ByteArrayInputStream(new byte[0])))
                .isInstanceOf(IOException.class);
    }
}