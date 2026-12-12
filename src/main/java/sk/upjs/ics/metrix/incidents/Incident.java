package sk.upjs.ics.metrix.incidents;

import lombok.Data;
import sk.upjs.ics.metrix.alerts.Severity;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

@Data
public class Incident {
    private Long id;
    private Long serverId;
    private Long ruleId;
    private Long containerId;
    private Long acknowledgedBy;
    private Long resolvedBy;
    private IncidentStatus status = IncidentStatus.OPEN;
    private Severity severity = Severity.HIGH;
    private Double triggeredValue;
    private String message;
    private String resolutionNote;
    private Instant createdAt;
    private Instant acknowledgedAt;
    private Instant resolvedAt;

    public static Incident fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static Incident fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var incident = new Incident();
        incident.setId(id);
        incident.setServerId(rs.getLong(aliasPrefix + "server_id"));
        incident.setRuleId(getNullableLong(rs, aliasPrefix + "rule_id"));
        incident.setContainerId(getNullableLong(rs, aliasPrefix + "container_id"));
        incident.setAcknowledgedBy(getNullableLong(rs, aliasPrefix + "acknowledged_by"));
        incident.setResolvedBy(getNullableLong(rs, aliasPrefix + "resolved_by"));

        incident.setStatus(IncidentStatus.valueOf(rs.getString(aliasPrefix + "status")));
        incident.setSeverity(Severity.valueOf(rs.getString(aliasPrefix + "severity")));

        double triggeredVal = rs.getDouble(aliasPrefix + "triggered_value");
        incident.setTriggeredValue(rs.wasNull() ? null : triggeredVal);

        incident.setMessage(rs.getString(aliasPrefix + "message"));
        incident.setResolutionNote(rs.getString(aliasPrefix + "resolution_note"));

        incident.setCreatedAt(getNullableInstant(rs, aliasPrefix + "created_at"));
        incident.setAcknowledgedAt(getNullableInstant(rs, aliasPrefix + "acknowledged_at"));
        incident.setResolvedAt(getNullableInstant(rs, aliasPrefix + "resolved_at"));

        return incident;
    }

    private static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : val;
    }

    private static Instant getNullableInstant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts != null ? ts.toInstant() : null;
    }
}