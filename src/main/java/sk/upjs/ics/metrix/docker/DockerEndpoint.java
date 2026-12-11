package sk.upjs.ics.metrix.docker;

import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.servers.Server;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public record DockerEndpoint(
        TransportType transportType,
        String target
) {
    public enum TransportType {
        UNIX_SOCKET,
        WINDOWS_NAMED_PIPE,
        TCP_HTTP
    }

    public DockerEndpoint {
        Objects.requireNonNull(transportType, "transportType cannot be null");
        if (target == null || target.isBlank()) {
            throw new BadRequestException("Docker endpoint target cannot be blank");
        }
    }

    public static DockerEndpoint parse(String rawUri, OperatingSystem os) {
        OperatingSystem effectiveOs = (os != null) ? os : OperatingSystem.detect();
        if (rawUri == null || rawUri.isBlank()) {
            return effectiveOs.defaultDockerEndpoint();
        }

        String trimmed = rawUri.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        if (lower.startsWith("unix://")) {
            String path = trimmed.substring("unix://".length());
            if (path.isBlank()) {
                path = "/var/run/docker.sock";
            }
            return new DockerEndpoint(TransportType.UNIX_SOCKET, path);
        }

        if (lower.startsWith("npipe://")) {
            String rawPipe = trimmed.substring("npipe://".length());
            String normalizedPipe = normalizeWindowsPipePath(rawPipe);
            return new DockerEndpoint(TransportType.WINDOWS_NAMED_PIPE, normalizedPipe);
        }

        if (trimmed.startsWith("\\\\.\\pipe\\") || trimmed.startsWith("//./pipe/")) {
            return new DockerEndpoint(TransportType.WINDOWS_NAMED_PIPE, normalizeWindowsPipePath(trimmed));
        }

        if (lower.startsWith("tcp://")) {
            String hostPort = trimmed.substring("tcp://".length());
            if (hostPort.isBlank()) {
                throw new BadRequestException("Invalid tcp:// Docker endpoint: " + rawUri);
            }
            return new DockerEndpoint(TransportType.TCP_HTTP, "http://" + hostPort);
        }

        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return new DockerEndpoint(TransportType.TCP_HTTP, trimmed);
        }

        throw new BadRequestException("Unsupported Docker endpoint scheme: " + rawUri);
    }

    public static DockerEndpoint forServer(
            Server server,
            String configuredLocalHost,
            Set<String> localIps,
            int tcpPort,
            OperatingSystem os
    ) {
        if (server == null) {
            throw new BadRequestException("Server cannot be null");
        }
        String ip = (server.getIpAddress() != null) ? server.getIpAddress().trim() : "";
        boolean isLocal = ip.isEmpty() || (localIps != null && localIps.contains(ip.toLowerCase(Locale.ROOT)));

        if (isLocal) {
            return parse(configuredLocalHost, os);
        }
        int effectivePort = (tcpPort > 0 && tcpPort <= 65535) ? tcpPort : 2375;
        return new DockerEndpoint(TransportType.TCP_HTTP, "http://" + ip + ":" + effectivePort);
    }

    static String normalizeWindowsPipePath(String rawPipe) {
        if (rawPipe == null || rawPipe.isBlank()) {
            return "\\\\.\\pipe\\docker_engine";
        }
        String pipe = rawPipe.replace('/', '\\');
        if (pipe.startsWith("\\\\.\\pipe\\")) {
            return pipe;
        }
        while (pipe.startsWith("\\")) {
            pipe = pipe.substring(1);
        }
        if (pipe.toLowerCase(Locale.ROOT).startsWith(".\\pipe\\")) {
            return "\\\\" + pipe;
        }
        if (pipe.toLowerCase(Locale.ROOT).startsWith("pipe\\")) {
            return "\\\\.\\" + pipe;
        }
        return "\\\\.\\pipe\\" + pipe;
    }
}