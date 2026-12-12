package sk.upjs.ics.metrix.metrics;

import java.time.Instant;

public record MetricBucketStats(
        Instant bucketTime,
        double avgCpu,
        double maxCpu,
        double avgRam,
        double maxRam,
        double avgDisk,
        Double avgTemperature,
        Double maxTemperature
) {
}