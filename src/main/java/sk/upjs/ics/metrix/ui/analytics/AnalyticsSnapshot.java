package sk.upjs.ics.metrix.ui.analytics;

import sk.upjs.ics.metrix.metrics.MetricBucketStats;

import java.util.List;
import java.util.Optional;

public record AnalyticsSnapshot(
        Long serverId,
        AnalyticsTimeRange timeRange,
        List<MetricBucketStats> buckets,
        Optional<MetricBucketStats> overallStats
        ) {
}
