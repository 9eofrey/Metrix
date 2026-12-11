package sk.upjs.ics.metrix.docker;

import java.time.Instant;

public record DockerContainerStats(
        String containerId,
        long cpuTotalUsage,
        long preCpuTotalUsage,
        long systemCpuUsage,
        long preSystemCpuUsage,
        int onlineCpus,
        Instant readTime,
        Instant preReadTime,
        long memoryUsedBytes,
        long memoryLimitBytes
) {
}