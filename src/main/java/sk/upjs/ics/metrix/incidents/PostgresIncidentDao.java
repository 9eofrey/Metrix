package sk.upjs.ics.metrix.incidents;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PostgresIncidentDao implements IncidentDao {

    private static final String SELECT_COLUMNS = """
            id, server_id, rule_id, container_id, acknowledged_by, resolved_by,
            status, severity, triggered_value, message, resolution_note,
            created_at, acknowledged_at, resolved_at
            """;

    private final JdbcOperations jdbc;

    private final RowMapper<Incident> rowMapper = (rs, rowNum) -> Incident.fromResultSet(rs);

    public PostgresIncidentDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<Incident> findAll(PageRequest pageRequest, IncidentStatus statusFilter, Long serverId) {
        PageRequest effectivePage = (pageRequest == null) ? PageRequest.defaultPage() : pageRequest;

        var whereClause = new StringBuilder(" WHERE 1=1 ");
        var filterParams = new ArrayList<Object>();

        if (statusFilter != null) {
            whereClause.append(" AND status = ? ");
            filterParams.add(statusFilter.name());
        }

        if (serverId != null) {
            whereClause.append(" AND server_id = ? ");
            filterParams.add(serverId);
        }

        String countSql = "SELECT COUNT(*) FROM incidents" + whereClause;
        Long totalCount = jdbc.queryForObject(countSql, Long.class, filterParams.toArray());
        long total = (totalCount == null) ? 0L : totalCount;

        if (total == 0L) {
            return new Page<>(List.of(), effectivePage.pageNumber(), effectivePage.pageSize(), 0L);
        }

        var pageParams = new ArrayList<>(filterParams);
        pageParams.add(effectivePage.pageSize());
        pageParams.add(effectivePage.offset());

        String dataSql = "SELECT " + SELECT_COLUMNS +
                " FROM incidents" + whereClause +
                " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";

        List<Incident> content = jdbc.query(dataSql, rowMapper, pageParams.toArray());
        return new Page<>(content, effectivePage.pageNumber(), effectivePage.pageSize(), total);
    }

    @Override
    public List<Incident> findRecent(int limit) {
        if (limit < 1) {
            throw new BadRequestException("Limit must be at least 1");
        }
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM incidents ORDER BY created_at DESC, id DESC LIMIT ?";
        return jdbc.query(sql, rowMapper, limit);
    }

    @Override
    public Optional<Incident> findLatestByRuleId(Long ruleId) {
        if (ruleId == null) {
            throw new BadRequestException("Rule id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM incidents WHERE rule_id = ? ORDER BY created_at DESC, id DESC LIMIT 1";
        List<Incident> results = jdbc.query(sql, rowMapper, ruleId);
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    @Override
    public Incident findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM incidents WHERE id = ?";
        List<Incident> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("Incident with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public Incident create(Incident incident) {
        validateForCreate(incident);

        IncidentStatus status = (incident.getStatus() != null) ? incident.getStatus() : IncidentStatus.OPEN;
        Severity severity = (incident.getSeverity() != null) ? incident.getSeverity() : Severity.HIGH;
        String message = incident.getMessage().trim();

        if (status == IncidentStatus.RESOLVED && incident.getResolvedAt() == null) {
            throw new BadRequestException("Resolved incident must have a resolvedAt timestamp");
        }
        if (status != IncidentStatus.RESOLVED && incident.getResolvedAt() != null) {
            throw new BadRequestException("Unresolved incident cannot have a resolvedAt timestamp");
        }

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        """
                        INSERT INTO incidents
                            (server_id, rule_id, container_id, status, severity,
                             triggered_value, message, resolution_note, resolved_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        new String[]{"id"}
                );
                ps.setLong(1, incident.getServerId());
                setNullableLong(ps, 2, incident.getRuleId());
                setNullableLong(ps, 3, incident.getContainerId());
                ps.setString(4, status.name());
                ps.setString(5, severity.name());
                if (incident.getTriggeredValue() != null) {
                    ps.setDouble(6, incident.getTriggeredValue());
                } else {
                    ps.setNull(6, Types.DOUBLE);
                }
                ps.setString(7, message);
                ps.setString(8, incident.getResolutionNote());
                if (incident.getResolvedAt() != null) {
                    ps.setTimestamp(9, Timestamp.from(incident.getResolvedAt()));
                } else {
                    ps.setNull(9, Types.TIMESTAMP_WITH_TIMEZONE);
                }
                return ps;
            }, keyHolder);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid incident reference or constraint violation: " + e.getMostSpecificCause().getMessage());
        }

        long id = keyHolder.getKey().longValue();
        return findById(id);
    }

    @Override
    public Incident acknowledge(Long incidentId, Long userId) {
        if (incidentId == null || userId == null) {
            throw new BadRequestException("Incident id and user id cannot be null");
        }

        Incident existing = findById(incidentId);
        if (existing.getStatus() == IncidentStatus.RESOLVED) {
            throw new ConflictException("Cannot acknowledge an already resolved incident");
        }

        try {
            jdbc.update(
                    """
                    UPDATE incidents
                    SET status = 'ACKNOWLEDGED',
                        acknowledged_by = ?,
                        acknowledged_at = GREATEST(NOW(), created_at)
                    WHERE id = ?
                    """,
                    userId,
                    incidentId
            );
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("User with id " + userId + " does not exist");
        }

        return findById(incidentId);
    }

    @Override
    public Incident resolve(Long incidentId, Long userId, String resolutionNote) {
        if (incidentId == null || userId == null) {
            throw new BadRequestException("Incident id and user id cannot be null");
        }

        Incident existing = findById(incidentId);
        if (existing.getStatus() == IncidentStatus.RESOLVED) {
            throw new ConflictException("Incident with id " + incidentId + " is already resolved");
        }

        String normalizedNote = (resolutionNote == null || resolutionNote.isBlank()) ? null : resolutionNote.trim();

        try {
            jdbc.update(
                    """
                    UPDATE incidents
                    SET status = 'RESOLVED',
                        resolved_by = ?,
                        resolution_note = ?,
                        resolved_at = GREATEST(NOW(), created_at)
                    WHERE id = ?
                    """,
                    userId,
                    normalizedNote,
                    incidentId
            );
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("User with id " + userId + " does not exist");
        }

        return findById(incidentId);
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        jdbc.update("DELETE FROM incidents WHERE id = ?", id);
    }

    private void validateForCreate(Incident incident) {
        if (incident == null) {
            throw new BadRequestException("Incident cannot be null");
        }
        if (incident.getId() != null) {
            throw new BadRequestException("New incident id must be null");
        }
        if (incident.getServerId() == null) {
            throw new BadRequestException("Incident serverId cannot be null");
        }
        if (incident.getMessage() == null || incident.getMessage().isBlank()) {
            throw new BadRequestException("Incident message cannot be blank");
        }
    }

    private void setNullableLong(java.sql.PreparedStatement ps, int index, Long value) throws java.sql.SQLException {
        if (value != null) {
            ps.setLong(index, value);
        } else {
            ps.setNull(index, Types.BIGINT);
        }
    }
}