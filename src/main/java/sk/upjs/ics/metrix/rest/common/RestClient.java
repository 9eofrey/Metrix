package sk.upjs.ics.metrix.rest.common;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

public class RestClient {

    private final String baseUrl;
    private final HttpClient httpClient;
    private final Duration timeout;

    public RestClient(String baseUrl) {
        this(baseUrl, Duration.ofSeconds(10));
    }

    public RestClient(String baseUrl, Duration timeout) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("REST API baseUrl cannot be blank");
        }
        String trimmed = baseUrl.trim();
        this.baseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        this.timeout = (timeout != null && !timeout.isNegative() && !timeout.isZero())
                ? timeout
                : Duration.ofSeconds(10);
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public <T> T get(String pathAndQuery, Class<T> responseType) {
        HttpResponse<String> response = send("GET", pathAndQuery, null);
        checkSuccess(response);
        return JsonMapper.fromJson(response.body(), responseType);
    }

    public <T> T get(String pathAndQuery, TypeReference<T> typeRef) {
        HttpResponse<String> response = send("GET", pathAndQuery, null);
        checkSuccess(response);
        return JsonMapper.fromJson(response.body(), typeRef);
    }

    public <T> Optional<T> getOptional(String pathAndQuery, Class<T> responseType) {
        HttpResponse<String> response = send("GET", pathAndQuery, null);
        if (response.statusCode() == 204) {
            return Optional.empty();
        }
        checkSuccess(response);
        if (response.body() == null || response.body().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(JsonMapper.fromJson(response.body(), responseType));
    }

    public <T> T post(String pathAndQuery, Object body, Class<T> responseType) {
        HttpResponse<String> response = send("POST", pathAndQuery, body);
        checkSuccess(response);
        return JsonMapper.fromJson(response.body(), responseType);
    }

    public void postVoid(String pathAndQuery, Object body) {
        HttpResponse<String> response = send("POST", pathAndQuery, body);
        checkSuccess(response);
    }

    public <T> T postAuth(String pathAndQuery, Object body, Class<T> responseType) throws AuthenticationException {
        HttpResponse<String> response = send("POST", pathAndQuery, body);
        if (response.statusCode() == 401) {
            throw new AuthenticationException(extractErrorMessage(response));
        }
        checkSuccess(response);
        return (responseType == Void.class) ? null : JsonMapper.fromJson(response.body(), responseType);
    }

    public <T> T put(String pathAndQuery, Object body, Class<T> responseType) {
        HttpResponse<String> response = send("PUT", pathAndQuery, body);
        checkSuccess(response);
        return JsonMapper.fromJson(response.body(), responseType);
    }

    public void putVoid(String pathAndQuery, Object body) {
        HttpResponse<String> response = send("PUT", pathAndQuery, body);
        checkSuccess(response);
    }

    public void patchVoid(String pathAndQuery, Object body) {
        HttpResponse<String> response = send("PATCH", pathAndQuery, body);
        checkSuccess(response);
    }

    public void delete(String pathAndQuery) {
        HttpResponse<String> response = send("DELETE", pathAndQuery, null);
        checkSuccess(response);
    }

    private HttpResponse<String> send(String method, String pathAndQuery, Object body) {
        Objects.requireNonNull(pathAndQuery, "pathAndQuery cannot be null");
        String normalizedPath = pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery;
        URI uri = URI.create(baseUrl + normalizedPath);

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "application/json");

        if (body != null) {
            String json = JsonMapper.toJson(body);
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        try {
            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("REST request interrupted: " + method + " " + uri, e);
        } catch (IOException e) {
            throw new IllegalStateException("REST API unreachable at " + uri + ": " + e.getMessage(), e);
        }
    }

    private void checkSuccess(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        String message = extractErrorMessage(response);
        switch (status) {
            case 400 -> throw new BadRequestException(message);
            case 404 -> throw new NotFoundException(message);
            case 409 -> throw new ConflictException(message);
            default -> throw new IllegalStateException("REST API error (HTTP " + status + "): " + message);
        }
    }

    private String extractErrorMessage(HttpResponse<String> response) {
        String body = response.body();
        if (body == null || body.isBlank()) {
            return "HTTP " + response.statusCode();
        }
        try {
            RestPayloads.ErrorResponse err = JsonMapper.fromJson(body, RestPayloads.ErrorResponse.class);
            if (err.message() != null && !err.message().isBlank()) {
                return err.message();
            }
        } catch (Exception ignored) {
        }
        return body;
    }
}
