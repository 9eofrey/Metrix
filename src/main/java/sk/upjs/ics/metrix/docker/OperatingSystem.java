package sk.upjs.ics.metrix.docker;

import java.util.Locale;

public enum OperatingSystem {
    LINUX,
    WINDOWS,
    MACOS,
    OTHER;

    public static OperatingSystem detect() {
        return detect(System.getProperty("os.name", ""));
    }

    public static OperatingSystem detect(String osName) {
        if (osName == null || osName.isBlank()) {
            return OTHER;
        }
        String normalized = osName.toLowerCase(Locale.ROOT);
        if (normalized.contains("win")) {
            return WINDOWS;
        }
        if (normalized.contains("linux")) {
            return LINUX;
        }
        if (normalized.contains("mac") || normalized.contains("darwin")) {
            return MACOS;
        }
        return OTHER;
    }

    public boolean isWindows() {
        return this == WINDOWS;
    }

    public boolean isUnixLike() {
        return this == LINUX || this == MACOS;
    }

    public DockerEndpoint defaultDockerEndpoint() {
        if (this == WINDOWS) {
            return new DockerEndpoint(DockerEndpoint.TransportType.WINDOWS_NAMED_PIPE, "\\\\.\\pipe\\docker_engine");
        }
        return new DockerEndpoint(DockerEndpoint.TransportType.UNIX_SOCKET, "/var/run/docker.sock");
    }
}