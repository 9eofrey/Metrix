package sk.upjs.ics.metrix.docker;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class DefaultDockerTransport implements DockerTransport {

    private final HttpClient tcpHttpClient;

    public DefaultDockerTransport() {
        this(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build());
    }

    public DefaultDockerTransport(HttpClient tcpHttpClient) {
        this.tcpHttpClient = Objects.requireNonNull(tcpHttpClient, "tcpHttpClient cannot be null");
    }

    @Override
    public DockerHttpResponse get(DockerEndpoint endpoint, String pathAndQuery, Duration timeout) throws IOException {
        Objects.requireNonNull(endpoint, "endpoint cannot be null");
        Duration effectiveTimeout = (timeout != null && !timeout.isNegative() && !timeout.isZero())
                ? timeout
                : Duration.ofSeconds(3);

        return switch (endpoint.transportType()) {
            case UNIX_SOCKET -> getViaUnixSocket(endpoint.target(), pathAndQuery, effectiveTimeout);
            case WINDOWS_NAMED_PIPE -> getViaWindowsNamedPipe(endpoint.target(), pathAndQuery, effectiveTimeout);
            case TCP_HTTP -> getViaTcpHttp(endpoint.target(), pathAndQuery, effectiveTimeout);
        };
    }

    private DockerHttpResponse getViaUnixSocket(String socketPath, String pathAndQuery, Duration timeout) throws IOException {
        var address = UnixDomainSocketAddress.of(Path.of(socketPath));
        SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
        return executeWithTimeout(channel, () -> {
            channel.connect(address);
            OutputStream out = Channels.newOutputStream(channel);
            out.write(Http11StreamCodec.buildGetRequest(pathAndQuery, "docker"));
            out.flush();
            InputStream in = new BufferedInputStream(Channels.newInputStream(channel));
            return Http11StreamCodec.readResponse(in);
        }, timeout);
    }

    private DockerHttpResponse getViaWindowsNamedPipe(String pipePath, String pathAndQuery, Duration timeout) throws IOException {
        RandomAccessFile pipe = new RandomAccessFile(pipePath, "rw");
        return executeWithTimeout(pipe, () -> {
            pipe.write(Http11StreamCodec.buildGetRequest(pathAndQuery, "docker"));
            var pipeInputStream = new InputStream() {
                @Override
                public int read() throws IOException {
                    return pipe.read();
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    return pipe.read(b, off, len);
                }
            };
            return Http11StreamCodec.readResponse(new BufferedInputStream(pipeInputStream));
        }, timeout);
    }

    private DockerHttpResponse getViaTcpHttp(String baseUrl, String pathAndQuery, Duration timeout) throws IOException {
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String normalizedPath = pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery;
        URI uri = URI.create(normalizedBase + normalizedPath);

        HttpRequest request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("User-Agent", "MetriX/1.0")
                .build();
        try {
            HttpResponse<String> response = tcpHttpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return new DockerHttpResponse(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Docker HTTP request interrupted", e);
        }
    }

    @FunctionalInterface
    private interface IoCallable<T> {
        T call() throws IOException;
    }

    private <T> T executeWithTimeout(AutoCloseable resource, IoCallable<T> task, Duration timeout) throws IOException {
        CompletableFuture<T> future = CompletableFuture.supplyAsync(() -> {
            try {
                return task.call();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            closeQuietly(resource);
            future.cancel(true);
            throw new IOException("Docker socket/pipe request timed out after " + timeout.toMillis() + " ms", e);
        } catch (InterruptedException e) {
            closeQuietly(resource);
            Thread.currentThread().interrupt();
            throw new IOException("Docker socket/pipe request interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re && re.getCause() instanceof IOException ioEx) {
                throw ioEx;
            }
            throw new IOException("Docker socket/pipe request failed", cause);
        } finally {
            closeQuietly(resource);
        }
    }

    private void closeQuietly(AutoCloseable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}