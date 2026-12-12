package sk.upjs.ics.metrix.alerts;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.sql.Types;
import java.util.List;

public class PostgresAlertRuleDao implements AlertRuleDao {

    private static final String SELECT_COLUMNS = """
            id, name, server_id, created_by, metric, operator, threshold,
            severity, duration_seconds, cooldown_seconds, is_active, created_at
            """;

    private final JdbcOperations jdbc;

    private final RowMapper<AlertRule> rowMapper = (rs, rowNum) -> AlertRule.fromResultSet(rs);

    public PostgresAlertRuleDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<AlertRule> findAll() {
        String sql = "SELECT " + SELECT_COLUMNS + " FROM alert_rules ORDER BY server_id ASC, name ASC";
        return jdbc.query(sql, rowMapper);
    }

    @Override
    public List<AlertRule> findByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM alert_rules WHERE server_id = ? ORDER BY name ASC";
        return jdbc.query(sql, rowMapper, serverId);
    }

    @Override
    public List<AlertRule> findActiveByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM alert_rules WHERE server_id = ? AND is_active = TRUE ORDER BY id ASC";
        return jdbc.query(sql, rowMapper, serverId);
    }

    @Override
    public AlertRule findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM alert_rules WHERE id = ?";
        List<AlertRule> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("Alert rule with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public AlertRule create(AlertRule rule) {
        validateForCreate(rule);

        String name = rule.getName().trim();
        ComparisonOperator operator = (rule.getOperator() != null) ? rule.getOperator() : ComparisonOperator.GT;
        Severity severity = (rule.getSeverity() != null) ? rule.getSeverity() : Severity.HIGH;

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        """
                        INSERT INTO alert_rules
                            (name, server_id, created_by, metric, operator, threshold,
                             severity, duration_seconds, cooldown_seconds, is_active)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        new String[]{"id"}
                );
                ps.setString(1, name);
                ps.setLong(2, rule.getServerId());
                if (rule.getCreatedBy() != null) {
                    ps.setLong(3, rule.getCreatedBy());
                } else {
                    ps.setNull(3, Types.BIGINT);
                }
                ps.setString(4, rule.getMetric().name());
                ps.setString(5, operator.name());
                ps.setDouble(6, rule.getThreshold());
                ps.setString(7, severity.name());
                ps.setInt(8, rule.getDurationSeconds());
                ps.setInt(9, rule.getCooldownSeconds());
                ps.setBoolean(10, rule.isActive());
                return ps;
            }, keyHolder);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server or user reference: " + e.getMostSpecificCause().getMessage());
        }

        long id = keyHolder.getKey().longValue();
        return findById(id);
    }

    @Override
    public AlertRule update(AlertRule rule) {
        validateForUpdate(rule);

        String name = rule.getName().trim();
        ComparisonOperator operator = (rule.getOperator() != null) ? rule.getOperator() : ComparisonOperator.GT;
        Severity severity = (rule.getSeverity() != null) ? rule.getSeverity() : Severity.HIGH;

        int affected;
        try {
            affected = jdbc.update(
                    """
                    UPDATE alert_rules
                    SET name = ?, server_id = ?, metric = ?, operator = ?, threshold = ?,
                        severity = ?, duration_seconds = ?, cooldown_seconds = ?, is_active = ?
                    WHERE id = ?
                    """,
                    name,
                    rule.getServerId(),
                    rule.getMetric().name(),
                    operator.name(),
                    rule.getThreshold(),
                    severity.name(),
                    rule.getDurationSeconds(),
                    rule.getCooldownSeconds(),
                    rule.isActive(),
                    rule.getId()
            );
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference: " + e.getMostSpecificCause().getMessage());
        }

        if (affected == 0) {
            throw new NotFoundException("Alert rule with id " + rule.getId() + " not found");
        }
        return findById(rule.getId());
    }

    @Override
    public void setActive(Long id, boolean active) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        int affected = jdbc.update("UPDATE alert_rules SET is_active = ? WHERE id = ?", active, id);
        if (affected == 0) {
            throw new NotFoundException("Alert rule with id " + id + " not found");
        }
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        jdbc.update("DELETE FROM alert_rules WHERE id = ?", id);
    }

    private void validateForCreate(AlertRule rule) {
        if (rule == null) {
            throw new BadRequestException("Alert rule cannot be null");
        }
        if (rule.getId() != null) {
            throw new BadRequestException("New alert rule id must be null");
        }
        validateCommonFields(rule);
    }

    private void validateForUpdate(AlertRule rule) {
        if (rule == null || rule.getId() == null) {
            throw new BadRequestException("Alert rule and id cannot be null");
        }
        validateCommonFields(rule);
    }

    private void validateCommonFields(AlertRule rule) {
        if (rule.getName() == null || rule.getName().isBlank()) {
            throw new BadRequestException("Alert rule name cannot be blank");
        }
        if (rule.getServerId() == null) {
            throw new BadRequestException("Alert rule serverId cannot be null");
        }
        if (rule.getMetric() == null) {
            throw new BadRequestException("Alert rule metric cannot be null");
        }
        if (rule.getDurationSeconds() < 0) {
            throw new BadRequestException("Duration seconds cannot be negative");
        }
        if (rule.getCooldownSeconds() < 0) {
            throw new BadRequestException("Cooldown seconds cannot be negative");
        }
    }
}