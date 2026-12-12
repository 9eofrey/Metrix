package sk.upjs.ics.metrix.docker;

import sk.upjs.ics.metrix.containers.ContainerStatus;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record DockerContainerInfo(
        String id,
        String name,
        String image,
        String state,
        String statusText,
        Integer publicPort,
        long sizeRootFsBytes,
        long sizeRwBytes
) {
    private static final Pattern EXITED_CODE_PATTERN = Pattern.compile("Exited\\s*\\((\\d+)\\)", Pattern.CASE_INSENSITIVE);

    public boolean isRunning() {
        return "running".equalsIgnoreCase(state) || "restarting".equalsIgnoreCase(state);
    }

    public ContainerStatus toContainerStatus() {
        if (state == null) {
            return ContainerStatus.STOPPED;
        }
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "running", "restarting" -> ContainerStatus.RUNNING;
            case "dead" -> ContainerStatus.CRASHED;
            case "exited" -> parseExitedStatus(statusText);
            default -> ContainerStatus.STOPPED;
        };
    }

    private static ContainerStatus parseExitedStatus(String statusText) {
        if (statusText == null || statusText.isBlank()) {
            return ContainerStatus.STOPPED;
        }
        Matcher matcher = EXITED_CODE_PATTERN.matcher(statusText);
        if (matcher.find()) {
            try {
                int exitCode = Integer.parseInt(matcher.group(1));
                return exitCode == 0 ? ContainerStatus.STOPPED : ContainerStatus.CRASHED;
            } catch (NumberFormatException ignored) {
                return ContainerStatus.STOPPED;
            }
        }
        return ContainerStatus.STOPPED;
    }
}