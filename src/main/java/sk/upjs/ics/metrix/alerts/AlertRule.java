package sk.upjs.ics.metrix.alerts;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

@Data
public class AlertRule {
    private Long id;
    private String name;
    private Long serverId;
    private Long createdBy;
    private MetricType metric;
    private ComparisonOperator operator = ComparisonOperator.GT;
    private double threshold;
    private Severity severity = Severity.HIGH;
    private int durationSeconds;
    private int cooldownSeconds = 60;
    private boolean active = true;
    private Instant createdAt;

    public static AlertRule fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static AlertRule fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var rule = new AlertRule();
        rule.setId(id);
        rule.setName(rs.getString(aliasPrefix + "name"));
        rule.setServerId(rs.getLong(aliasPrefix + "server_id"));

        long createdByVal = rs.getLong(aliasPrefix + "created_by");
        rule.setCreatedBy(rs.wasNull() ? null : createdByVal);

        rule.setMetric(MetricType.valueOf(rs.getString(aliasPrefix + "metric")));
        rule.setOperator(ComparisonOperator.valueOf(rs.getString(aliasPrefix + "operator")));
        rule.setThreshold(rs.getDouble(aliasPrefix + "threshold"));
        rule.setSeverity(Severity.valueOf(rs.getString(aliasPrefix + "severity")));
        rule.setDurationSeconds(rs.getInt(aliasPrefix + "duration_seconds"));
        rule.setCooldownSeconds(rs.getInt(aliasPrefix + "cooldown_seconds"));
        rule.setActive(rs.getBoolean(aliasPrefix + "is_active"));

        Timestamp createdTs = rs.getTimestamp(aliasPrefix + "created_at");
        rule.setCreatedAt(createdTs != null ? createdTs.toInstant() : null);

        return rule;
    }
}