package sk.upjs.ics.metrix.metrics;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface MetricLogDao {

    void insert(MetricLog log);

    void insertBatch(List<MetricLog> logs);

    Optional<MetricLog> findLatestByServerId(Long serverId);

    Map<Long, MetricLog> findLatestForAllServers();

    List<MetricBucketStats> findBucketedStats(Long serverId, Instant from, Instant to, String bucketInterval);

    Optional<MetricBucketStats> findOverallStats(Long serverId, Instant from, Instant to);
}