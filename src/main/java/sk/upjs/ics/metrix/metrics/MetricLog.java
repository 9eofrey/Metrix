package sk.upjs.ics.metrix.metrics;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

public record MetricLog(
        Instant time,
        Long serverId,
        double cpuUsage,
        double ramUsage,
        double diskUsage,
        Double temperature
) {
    public static MetricLog fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static MetricLog fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        Timestamp ts = rs.getTimestamp(aliasPrefix + "time");
        if (ts == null) {
            return null;
        }

        double tempVal = rs.getDouble(aliasPrefix + "temperature");
        Double temp = rs.wasNull() ? null : tempVal;

        return new MetricLog(
                ts.toInstant(),
                rs.getLong(aliasPrefix + "server_id"),
                rs.getDouble(aliasPrefix + "cpu_usage"),
                rs.getDouble(aliasPrefix + "ram_usage"),
                rs.getDouble(aliasPrefix + "disk_usage"),
                temp
        );
    }
}