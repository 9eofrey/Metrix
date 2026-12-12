package sk.upjs.ics.metrix.docker;

public record DockerHttpResponse(
        int statusCode,
        String body
) {
    public boolean is2xx() {
        return statusCode >= 200 && statusCode < 300;
    }
}