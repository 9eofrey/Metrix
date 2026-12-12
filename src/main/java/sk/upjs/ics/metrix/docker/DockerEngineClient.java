package sk.upjs.ics.metrix.docker;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class DockerEngineClient {

    private final DockerTransport transport;
    private final Duration timeout;

    public DockerEngineClient(DockerTransport transport, Duration timeout) {
        this.transport = Objects.requireNonNull(transport, "transport cannot be null");
        this.timeout = (timeout != null && !timeout.isNegative() && !timeout.isZero())
                ? timeout
                : Duration.ofSeconds(3);
    }

    public boolean ping(DockerEndpoint endpoint) throws IOException {
        DockerHttpResponse response = transport.get(endpoint, "/_ping", timeout);
        return response.is2xx() && "OK".equalsIgnoreCase(response.body().trim());
    }

    public List<DockerContainerInfo> listContainers(DockerEndpoint endpoint) throws IOException {
        DockerHttpResponse response = transport.get(endpoint, "/containers/json?all=true&size=true", timeout);
        if (!response.is2xx()) {
            throw new IOException("Docker /containers/json returned HTTP " + response.statusCode() + ": " + response.body());
        }

        List<Object> items = DockerJsonParser.asArray(DockerJsonParser.parse(response.body()));
        var result = new ArrayList<DockerContainerInfo>(items.size());

        for (Object item : items) {
            Map<String, Object> obj = DockerJsonParser.asObject(item);
            String id = DockerJsonParser.getString(obj, "Id");
            if (id == null || id.isBlank()) {
                continue;
            }

            List<Object> names = DockerJsonParser.asArray(obj.get("Names"));
            String rawName = (!names.isEmpty() && names.get(0) instanceof String s) ? s : id.substring(0, Math.min(12, id.length()));
            String cleanName = rawName.startsWith("/") ? rawName.substring(1) : rawName;

            String image = DockerJsonParser.getString(obj, "Image");
            String state = DockerJsonParser.getString(obj, "State");
            String statusText = DockerJsonParser.getString(obj, "Status");
            long sizeRootFs = DockerJsonParser.getLong(obj, "SizeRootFs", 0L);
            long sizeRw = DockerJsonParser.getLong(obj, "SizeRw", 0L);

            Integer publicPort = extractFirstPublicPort(DockerJsonParser.asArray(obj.get("Ports")));

            result.add(new DockerContainerInfo(
                    id,
                    cleanName,
                    (image != null && !image.isBlank()) ? image : "alpine:latest",
                    state,
                    statusText,
                    publicPort,
                    sizeRootFs,
                    sizeRw
            ));
        }

        return result;
    }

    public DockerContainerStats fetchContainerStats(DockerEndpoint endpoint, String containerId) throws IOException {
        if (containerId == null || containerId.isBlank()) {
            throw new IllegalArgumentException("containerId cannot be blank");
        }
        String path = "/containers/" + containerId + "/stats?stream=false&one-shot=true";
        DockerHttpResponse response = transport.get(endpoint, path, timeout);
        if (!response.is2xx()) {
            throw new IOException("Docker stats for " + containerId + " returned HTTP " + response.statusCode());
        }
        return DockerStatsCalculator.parseStats(containerId, response.body());
    }

    private Integer extractFirstPublicPort(List<Object> portsArray) {
        for (Object portObj : portsArray) {
            Map<String, Object> portMap = DockerJsonParser.asObject(portObj);
            long pub = DockerJsonParser.getLong(portMap, "PublicPort", 0L);
            if (pub >= 1 && pub <= 65535) {
                return (int) pub;
            }
        }
        return null;
    }
}