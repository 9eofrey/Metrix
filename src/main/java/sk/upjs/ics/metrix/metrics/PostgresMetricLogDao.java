package sk.upjs.ics.metrix.metrics;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import sk.upjs.ics.metrix.exceptions.BadRequestException;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public class PostgresMetricLogDao implements MetricLogDao {

    private static final Pattern INTERVAL_PATTERN =
            Pattern.compile("^\\d+\\s+(second|seconds|minute|minutes|hour|hours|day|days)$", Pattern.CASE_INSENSITIVE);

    private static final String INSERT_SQL = """
            INSERT INTO metric_logs (time, server_id, cpu_usage, ram_usage, disk_usage, temperature)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (time, server_id)
            DO UPDATE SET
                cpu_usage   = EXCLUDED.cpu_usage,
                ram_usage   = EXCLUDED.ram_usage,
                disk_usage  = EXCLUDED.disk_usage,
                temperature = EXCLUDED.temperature
            """;

    private final JdbcOperations jdbc;

    private final RowMapper<MetricLog> rowMapper = (rs, rowNum) -> MetricLog.fromResultSet(rs);

    public PostgresMetricLogDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(MetricLog log) {
        validateMetricLog(log);
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(INSERT_SQL);
                bindMetricLog(ps, log);
                return ps;
            });
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or metric value: " + e.getMostSpecificCause().getMessage());
        }
    }

    @Override
    public void insertBatch(List<MetricLog> logs) {
        if (logs == null) {
            throw new BadRequestException("Metric logs list cannot be null");
        }
        if (logs.isEmpty()) {
            return;
        }
        for (MetricLog log : logs) {
            validateMetricLog(log);
        }

        try {
            jdbc.batchUpdate(INSERT_SQL, logs, logs.size(), this::bindMetricLog);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or metric value in batch: " + e.getMostSpecificCause().getMessage());
        }
    }

    @Override
    public Optional<MetricLog> findLatestByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        String sql = """
                SELECT time, server_id, cpu_usage, ram_usage, disk_usage, temperature
                FROM metric_logs
                WHERE server_id = ?
                ORDER BY time DESC
                LIMIT 1
                """;
        List<MetricLog> results = jdbc.query(sql, rowMapper, serverId);
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    @Override
    public Map<Long, MetricLog> findLatestForAllServers() {
        String sql = """
                SELECT DISTINCT ON (server_id)
                    time, server_id, cpu_usage, ram_usage, disk_usage, temperature
                FROM metric_logs
                ORDER BY server_id ASC, time DESC
                """;
        return jdbc.query(sql, rs -> {
            var map = new LinkedHashMap<Long, MetricLog>();
            while (rs.next()) {
                MetricLog metric = MetricLog.fromResultSet(rs);
                if (metric != null) {
                    map.put(metric.serverId(), metric);
                }
            }
            return map;
        });
    }

    @Override
    public List<MetricBucketStats> findBucketedStats(Long serverId, Instant from, Instant to, String bucketInterval) {
        validateTimeRange(serverId, from, to);
        String interval = validateInterval(bucketInterval);

        String sql = """
                SELECT
                    time_bucket(CAST(? AS INTERVAL), time) AS bucket,
                    AVG(cpu_usage)   AS avg_cpu,
                    MAX(cpu_usage)   AS max_cpu,
                    AVG(ram_usage)   AS avg_ram,
                    MAX(ram_usage)   AS max_ram,
                    AVG(disk_usage)  AS avg_disk,
                    AVG(temperature) AS avg_temp,
                    MAX(temperature) AS max_temp
                FROM metric_logs
                WHERE server_id = ?
                  AND time >= ?
                  AND time <= ?
                GROUP BY bucket
                ORDER BY bucket ASC
                """;

        return jdbc.query(
                sql,
                (rs, rowNum) -> mapBucketStats(rs, rs.getTimestamp("bucket").toInstant()),
                interval,
                serverId,
                Timestamp.from(from),
                Timestamp.from(to)
        );
    }

    @Override
    public Optional<MetricBucketStats> findOverallStats(Long serverId, Instant from, Instant to) {
        validateTimeRange(serverId, from, to);

        String sql = """
                SELECT
                    COUNT(*)         AS sample_count,
                    AVG(cpu_usage)   AS avg_cpu,
                    MAX(cpu_usage)   AS max_cpu,
                    AVG(ram_usage)   AS avg_ram,
                    MAX(ram_usage)   AS max_ram,
                    AVG(disk_usage)  AS avg_disk,
                    AVG(temperature) AS avg_temp,
                    MAX(temperature) AS max_temp
                FROM metric_logs
                WHERE server_id = ?
                  AND time >= ?
                  AND time <= ?
                """;

        return jdbc.query(
                sql,
                rs -> {
                    if (!rs.next() || rs.getLong("sample_count") == 0L) {
                        return Optional.empty();
                    }
                    return Optional.of(mapBucketStats(rs, from));
                },
                serverId,
                Timestamp.from(from),
                Timestamp.from(to)
        );
    }

    private MetricBucketStats mapBucketStats(ResultSet rs, Instant bucketTime) throws SQLException {
        double avgTempVal = rs.getDouble("avg_temp");
        Double avgTemp = rs.wasNull() ? null : avgTempVal;

        double maxTempVal = rs.getDouble("max_temp");
        Double maxTemp = rs.wasNull() ? null : maxTempVal;

        return new MetricBucketStats(
                bucketTime,
                rs.getDouble("avg_cpu"),
                rs.getDouble("max_cpu"),
                rs.getDouble("avg_ram"),
                rs.getDouble("max_ram"),
                rs.getDouble("avg_disk"),
                avgTemp,
                maxTemp
        );
    }

    private void bindMetricLog(PreparedStatement ps, MetricLog log) throws SQLException {
        ps.setTimestamp(1, Timestamp.from(log.time()));
        ps.setLong(2, log.serverId());
        ps.setDouble(3, log.cpuUsage());
        ps.setDouble(4, log.ramUsage());
        ps.setDouble(5, log.diskUsage());
        if (log.temperature() != null) {
            ps.setDouble(6, log.temperature());
        } else {
            ps.setNull(6, Types.DOUBLE);
        }
    }

    private void validateMetricLog(MetricLog log) {
        if (log == null) {
            throw new BadRequestException("Metric log cannot be null");
        }
        if (log.time() == null) {
            throw new BadRequestException("Metric timestamp cannot be null");
        }
        if (log.serverId() == null) {
            throw new BadRequestException("Metric serverId cannot be null");
        }
        validatePercentage("CPU usage", log.cpuUsage());
        validatePercentage("RAM usage", log.ramUsage());
        validatePercentage("Disk usage", log.diskUsage());
        if (log.temperature() != null && (log.temperature() < -50.0 || log.temperature() > 150.0)) {
            throw new BadRequestException("Temperature must be between -50 and 150 °C");
        }
    }

    private void validatePercentage(String fieldName, double value) {
        if (Double.isNaN(value) || value < 0.0 || value > 100.0) {
            throw new BadRequestException(fieldName + " must be between 0 and 100");
        }
    }

    private void validateTimeRange(Long serverId, Instant from, Instant to) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        if (from == null || to == null) {
            throw new BadRequestException("Time range bounds cannot be null");
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("Start time cannot be after end time");
        }
    }

    private String validateInterval(String rawInterval) {
        if (rawInterval == null || rawInterval.isBlank()) {
            throw new BadRequestException("Bucket interval cannot be blank");
        }
        String normalized = rawInterval.trim();
        if (!INTERVAL_PATTERN.matcher(normalized).matches()) {
            throw new BadRequestException("Invalid bucket interval format: '" + rawInterval + "'");
        }
        return normalized;
    }
}