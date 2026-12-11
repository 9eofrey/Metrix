package sk.upjs.ics.metrix.docker;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

public final class DockerStatsCalculator {

    public record CpuSample(long containerCpuTotal, long systemCpuTotal, Instant readTime) {
    }

    private DockerStatsCalculator() {
    }

    public static DockerContainerStats parseStats(String containerId, String json) {
        Map<String, Object> root = DockerJsonParser.asObject(DockerJsonParser.parse(json));

        Map<String, Object> cpuStats = DockerJsonParser.asObject(root.get("cpu_stats"));
        Map<String, Object> cpuUsage = DockerJsonParser.asObject(cpuStats.get("cpu_usage"));
        long cpuTotal = DockerJsonParser.getLong(cpuUsage, "total_usage", 0L);
        long systemCpu = DockerJsonParser.getLong(cpuStats, "system_cpu_usage", 0L);

        int onlineCpus = (int) DockerJsonParser.getLong(cpuStats, "online_cpus", 0L);
        if (onlineCpus <= 0) {
            List<Object> perCpu = DockerJsonParser.asArray(cpuUsage.get("percpu_usage"));
            onlineCpus = perCpu.size();
        }
        if (onlineCpus <= 0) {
            onlineCpus = (int) DockerJsonParser.getLong(root, "num_procs", 0L);
        }

        Map<String, Object> preCpuStats = DockerJsonParser.asObject(root.get("precpu_stats"));
        Map<String, Object> preCpuUsage = DockerJsonParser.asObject(preCpuStats.get("cpu_usage"));
        long preCpuTotal = DockerJsonParser.getLong(preCpuUsage, "total_usage", 0L);
        long preSystemCpu = DockerJsonParser.getLong(preCpuStats, "system_cpu_usage", 0L);

        Instant readTime = parseInstantSafe(DockerJsonParser.getString(root, "read"));
        Instant preReadTime = parseInstantSafe(DockerJsonParser.getString(root, "preread"));

        Map<String, Object> memStats = DockerJsonParser.asObject(root.get("memory_stats"));
        long memUsage = DockerJsonParser.getLong(memStats, "usage", 0L);
        long memLimit = DockerJsonParser.getLong(memStats, "limit", 0L);
        long privateWorkingSet = DockerJsonParser.getLong(memStats, "privateworkingset", 0L);

        long usedMemory;
        if (privateWorkingSet > 0L) {
            // Windows WCOW container memory metric
            usedMemory = privateWorkingSet;
        } else {
            Map<String, Object> memDetails = DockerJsonParser.asObject(memStats.get("stats"));
            long cache = DockerJsonParser.getLong(memDetails, "cache", -1L);
            if (cache < 0L) {
                // cgroups v2 uses inactive_file instead of cache
                cache = DockerJsonParser.getLong(memDetails, "inactive_file", 0L);
            }
            usedMemory = (cache > 0L && memUsage >= cache) ? (memUsage - cache) : memUsage;
        }

        return new DockerContainerStats(
                containerId,
                cpuTotal,
                preCpuTotal,
                systemCpu,
                preSystemCpu,
                onlineCpus,
                readTime,
                preReadTime,
                Math.max(0L, usedMemory),
                Math.max(0L, memLimit)
        );
    }

    /**
     * Computes host-level CPU utilization percentage [0.0..100.0] contributed by one container.
     * Supports both Linux cgroups (system_cpu_usage) and Windows containers (read/preread + num_procs).
     */
    public static double computeHostCpuPercent(
            DockerContainerStats stats,
            CpuSample cachedPrevious,
            int serverCpuCores
    ) {
        if (stats == null) {
            return 0.0;
        }

        long effectivePreCpu = stats.preCpuTotalUsage();
        long effectivePreSystem = stats.preSystemCpuUsage();
        Instant effectivePreRead = stats.preReadTime();

        boolean hasPreCpu = effectivePreCpu > 0L && (effectivePreSystem > 0L || effectivePreRead != null);
        if (!hasPreCpu && cachedPrevious != null) {
            effectivePreCpu = cachedPrevious.containerCpuTotal();
            effectivePreSystem = cachedPrevious.systemCpuTotal();
            effectivePreRead = cachedPrevious.readTime();
        }

        long cpuDelta = stats.cpuTotalUsage() - effectivePreCpu;
        if (cpuDelta <= 0L) {
            return 0.0;
        }

        int effectiveHostCores = (serverCpuCores > 0)
                ? serverCpuCores
                : Math.max(1, stats.onlineCpus());

        // 1. Linux cgroups path
        long systemDelta = stats.systemCpuUsage() - effectivePreSystem;
        if (stats.systemCpuUsage() > 0L && effectivePreSystem > 0L && systemDelta > 0L) {
            int containerCpus = (stats.onlineCpus() > 0) ? stats.onlineCpus() : effectiveHostCores;
            double containerCpuPercent = ((double) cpuDelta / (double) systemDelta) * containerCpus * 100.0;
            double hostNormalized = containerCpuPercent * ((double) containerCpus / (double) effectiveHostCores)
                    / Math.max(1, containerCpus);
            // Equivalent to: (cpuDelta / systemDelta) * (containerCpus / effectiveHostCores) * 100.0
            return clamp(hostNormalized, 0.0, 100.0);
        }

        // 2. Windows containers (WCOW) path: cpu_usage is in 100ns intervals
        if (stats.readTime() != null && effectivePreRead != null && stats.readTime().isAfter(effectivePreRead)) {
            long interval100Ns = Duration.between(effectivePreRead, stats.readTime()).toNanos() / 100L;
            if (interval100Ns > 0L) {
                double windowsHostPercent = ((double) cpuDelta / (double) (interval100Ns * effectiveHostCores)) * 100.0;
                return clamp(windowsHostPercent, 0.0, 100.0);
            }
        }

        return 0.0;
    }

    public static double computeHostRamPercent(long totalUsedRamBytes, int serverTotalRamGb) {
        if (totalUsedRamBytes <= 0L || serverTotalRamGb <= 0) {
            return 0.0;
        }
        double capacityBytes = serverTotalRamGb * 1024.0 * 1024.0 * 1024.0;
        return clamp((totalUsedRamBytes / capacityBytes) * 100.0, 0.0, 100.0);
    }

    public static double computeHostDiskPercent(long totalDiskBytes, int serverTotalDiskGb) {
        if (totalDiskBytes <= 0L || serverTotalDiskGb <= 0) {
            return 0.0;
        }
        double capacityBytes = serverTotalDiskGb * 1024.0 * 1024.0 * 1024.0;
        return clamp((totalDiskBytes / capacityBytes) * 100.0, 0.0, 100.0);
    }

    private static Instant parseInstantSafe(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.isBlank() || isoTimestamp.startsWith("0001-01-01")) {
            return null;
        }
        try {
            return Instant.parse(isoTimestamp);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}