package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricBucketStats;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.rest.common.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class RestMetricLogDao implements MetricLogDao {

    private final RestClient client;

    public RestMetricLogDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public void insert(MetricLog log) {
        if (log == null) {
            throw new BadRequestException("Metric log cannot be null");
        }
        client.postVoid("/api/metrics", log);
    }

    @Override
    public void insertBatch(List<MetricLog> logs) {
        if (logs == null) {
            throw new BadRequestException("Metric logs list cannot be null");
        }
        if (logs.isEmpty()) {
            return;
        }
        client.postVoid("/api/metrics/batch", logs);
    }

    @Override
    public Optional<MetricLog> findLatestByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.getOptional("/api/metrics/latest/" + serverId, MetricLog.class);
    }

    @Override
    public Map<Long, MetricLog> findLatestForAllServers() {
        return client.get("/api/metrics/latest", new TypeReference<>() {});
    }

    @Override
    public List<MetricBucketStats> findBucketedStats(Long serverId, Instant from, Instant to, String bucketInterval) {
        if (serverId == null || from == null || to == null) {
            throw new BadRequestException("Server id and time range bounds cannot be null");
        }
        if (bucketInterval == null || bucketInterval.isBlank()) {
            throw new BadRequestException("Bucket interval cannot be blank");
        }
        String path = "/api/metrics/buckets?serverId=" + serverId
                + "&from=" + RestClient.encode(from.toString())
                + "&to=" + RestClient.encode(to.toString())
                + "&interval=" + RestClient.encode(bucketInterval.trim());
        return client.get(path, new TypeReference<>() {});
    }

    @Override
    public Optional<MetricBucketStats> findOverallStats(Long serverId, Instant from, Instant to) {
        if (serverId == null || from == null || to == null) {
            throw new BadRequestException("Server id and time range bounds cannot be null");
        }
        String path = "/api/metrics/overall?serverId=" + serverId
                + "&from=" + RestClient.encode(from.toString())
                + "&to=" + RestClient.encode(to.toString());
        return client.getOptional(path, MetricBucketStats.class);
    }
}
