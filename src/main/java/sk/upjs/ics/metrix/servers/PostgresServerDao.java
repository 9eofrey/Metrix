package sk.upjs.ics.metrix.servers;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class PostgresServerDao implements ServerDao {

    private static final String SELECT_COLUMNS = """
            s.id, s.name, s.ip_address, s.os, s.cpu_cores, s.total_ram_gb, s.total_disk_gb,
            s.status, s.polling_enabled, s.created_at, s.updated_at,
            l.id AS loc_id, l.name AS loc_name, l.room_number AS loc_room_number, l.description AS loc_description,
            t.id AS tag_id, t.name AS tag_name, t.color_hex AS tag_color_hex
            """;

    private static final String JOINS = """
            LEFT JOIN locations l    ON s.location_id = l.id
            LEFT JOIN server_tags st ON s.id = st.server_id
            LEFT JOIN tags t         ON st.tag_id = t.id
            """;

    private final JdbcOperations jdbc;

    private final ResultSetExtractor<List<Server>> resultSetExtractor = rs -> {
        var processed = new LinkedHashMap<Long, Server>();

        while (rs.next()) {
            long id = rs.getLong("id");
            Server server = processed.get(id);
            if (server == null) {
                server = Server.fromResultSet(rs);
                Location location = Location.fromResultSet(rs, "loc_");
                server.setLocation(location);
                processed.put(id, server);
            }

            Tag tag = Tag.fromResultSet(rs, "tag_");
            if (tag != null) {
                server.getTags().add(tag);
            }
        }

        return new ArrayList<>(processed.values());
    };

    public PostgresServerDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Server> findAll() {
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM servers s " + JOINS +
                " ORDER BY s.name ASC, t.name ASC";
        return jdbc.query(sql, resultSetExtractor);
    }

    @Override
    public Page<Server> findAll(PageRequest pageRequest, String searchQuery, Long locationId, Long tagId) {
        PageRequest effectivePage = (pageRequest == null) ? PageRequest.defaultPage() : pageRequest;

        var whereClause = new StringBuilder(" WHERE 1=1 ");
        var filterParams = new ArrayList<Object>();

        if (searchQuery != null && !searchQuery.isBlank()) {
            String pattern = "%" + searchQuery.trim() + "%";
            whereClause.append(" AND (s.name ILIKE ? OR s.ip_address ILIKE ? OR COALESCE(s.os, '') ILIKE ?) ");
            filterParams.add(pattern);
            filterParams.add(pattern);
            filterParams.add(pattern);
        }

        if (locationId != null) {
            whereClause.append(" AND s.location_id = ? ");
            filterParams.add(locationId);
        }

        if (tagId != null) {
            whereClause.append(" AND EXISTS (SELECT 1 FROM server_tags stf WHERE stf.server_id = s.id AND stf.tag_id = ?) ");
            filterParams.add(tagId);
        }


        String countSql = "SELECT COUNT(*) FROM servers s" + whereClause;
        Long totalCount = jdbc.queryForObject(countSql, Long.class, filterParams.toArray());
        long total = (totalCount == null) ? 0L : totalCount;

        if (total == 0L) {
            return new Page<>(List.of(), effectivePage.pageNumber(), effectivePage.pageSize(), 0L);
        }


        var pageParams = new ArrayList<>(filterParams);
        pageParams.add(effectivePage.pageSize());
        pageParams.add(effectivePage.offset());

        String dataSql = "SELECT " + SELECT_COLUMNS +
                " FROM (SELECT s.* FROM servers s" + whereClause +
                " ORDER BY s.name ASC LIMIT ? OFFSET ?) AS s " +
                JOINS +
                " ORDER BY s.name ASC, t.name ASC";

        List<Server> content = jdbc.query(dataSql, resultSetExtractor, pageParams.toArray());
        return new Page<>(content, effectivePage.pageNumber(), effectivePage.pageSize(), total);
    }

    @Override
    public List<Server> findAccessibleByUser(Long userId) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM servers s " + JOINS +
                " WHERE EXISTS (SELECT 1 FROM app_users u WHERE u.id = ? AND u.role = 'ADMIN') " +
                "    OR EXISTS (SELECT 1 FROM user_server_access usa WHERE usa.server_id = s.id AND usa.user_id = ?) " +
                " ORDER BY s.name ASC, t.name ASC";
        return jdbc.query(sql, resultSetExtractor, userId, userId);
    }

    @Override
    public List<Server> findAllPollingEnabled() {
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM servers s " + JOINS +
                " WHERE s.polling_enabled = TRUE AND s.status <> 'MAINTENANCE' " +
                " ORDER BY s.id ASC, t.name ASC";
        return jdbc.query(sql, resultSetExtractor);
    }

    @Override
    public Server findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS +
                " FROM servers s " + JOINS +
                " WHERE s.id = ? " +
                " ORDER BY t.name ASC";
        List<Server> results = jdbc.query(sql, resultSetExtractor, id);
        if (results == null || results.isEmpty()) {
            throw new NotFoundException("Server with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public Server create(Server server) {
        validateForCreate(server);

        String name = server.getName().trim();
        String ip = server.getIpAddress().trim();
        ServerStatus status = (server.getStatus() != null) ? server.getStatus() : ServerStatus.OFFLINE;
        Long locationId = (server.getLocation() != null) ? server.getLocation().getId() : null;

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        """
                        INSERT INTO servers
                            (name, ip_address, os, cpu_cores, total_ram_gb, total_disk_gb, status, polling_enabled, location_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        new String[]{"id"}
                );
                ps.setString(1, name);
                ps.setString(2, ip);
                ps.setString(3, server.getOs());
                ps.setInt(4, server.getCpuCores());
                ps.setInt(5, server.getTotalRamGb());
                ps.setInt(6, server.getTotalDiskGb());
                ps.setString(7, status.name());
                ps.setBoolean(8, server.isPollingEnabled());
                if (locationId != null) {
                    ps.setLong(9, locationId);
                } else {
                    ps.setNull(9, Types.BIGINT);
                }
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Server with IP address '" + ip + "' already exists");
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or constraint violation: " + e.getMostSpecificCause().getMessage());
        }

        long serverId = keyHolder.getKey().longValue();
        replaceServerTags(serverId, server);
        return findById(serverId);
    }

    @Override
    public Server update(Server server) {
        validateForUpdate(server);

        String name = server.getName().trim();
        String ip = server.getIpAddress().trim();
        ServerStatus status = (server.getStatus() != null) ? server.getStatus() : ServerStatus.OFFLINE;
        Long locationId = (server.getLocation() != null) ? server.getLocation().getId() : null;

        int affected;
        try {
            affected = jdbc.update(
                    """
                    UPDATE servers
                    SET name = ?, ip_address = ?, os = ?, cpu_cores = ?, total_ram_gb = ?,
                        total_disk_gb = ?, status = ?, polling_enabled = ?, location_id = ?
                    WHERE id = ?
                    """,
                    name,
                    ip,
                    server.getOs(),
                    server.getCpuCores(),
                    server.getTotalRamGb(),
                    server.getTotalDiskGb(),
                    status.name(),
                    server.isPollingEnabled(),
                    locationId,
                    server.getId()
            );
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Server with IP address '" + ip + "' already exists");
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or constraint violation: " + e.getMostSpecificCause().getMessage());
        }

        if (affected == 0) {
            throw new NotFoundException("Server with id " + server.getId() + " not found");
        }

        replaceServerTags(server.getId(), server);
        return findById(server.getId());
    }

    @Override
    public void updateStatus(Long serverId, ServerStatus status) {
        if (serverId == null || status == null) {
            throw new BadRequestException("Server id and status cannot be null");
        }
        int affected = jdbc.update("UPDATE servers SET status = ? WHERE id = ?", status.name(), serverId);
        if (affected == 0) {
            throw new NotFoundException("Server with id " + serverId + " not found");
        }
    }

    @Override
    public void updatePollingEnabled(Long serverId, boolean enabled) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        int affected = jdbc.update("UPDATE servers SET polling_enabled = ? WHERE id = ?", enabled, serverId);
        if (affected == 0) {
            throw new NotFoundException("Server with id " + serverId + " not found");
        }
    }

    @Override
    public void grantAccess(Long userId, Long serverId, AccessLevel level) {
        if (userId == null || serverId == null || level == null) {
            throw new BadRequestException("User id, server id and access level cannot be null");
        }
        try {
            jdbc.update(
                    """
                    INSERT INTO user_server_access (user_id, server_id, access_level)
                    VALUES (?, ?, ?)
                    ON CONFLICT (user_id, server_id)
                    DO UPDATE SET access_level = EXCLUDED.access_level
                    """,
                    userId,
                    serverId,
                    level.name()
            );
        } catch (DataIntegrityViolationException e) {
            throw new NotFoundException("User or server not found when granting access");
        }
    }

    @Override
    public void revokeAccess(Long userId, Long serverId) {
        if (userId == null || serverId == null) {
            throw new BadRequestException("User id and server id cannot be null");
        }
        jdbc.update("DELETE FROM user_server_access WHERE user_id = ? AND server_id = ?", userId, serverId);
    }

    @Override
    public Map<Long, AccessLevel> findUserAccessByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return jdbc.query(
                "SELECT user_id, access_level FROM user_server_access WHERE server_id = ? ORDER BY user_id ASC",
                rs -> {
                    var map = new LinkedHashMap<Long, AccessLevel>();
                    while (rs.next()) {
                        map.put(rs.getLong("user_id"), AccessLevel.valueOf(rs.getString("access_level")));
                    }
                    return map;
                },
                serverId
        );
    }

    @Override
    public DashboardKpi getDashboardKpi() {
        String sql = """
                SELECT
                    (SELECT COUNT(*) FROM servers) AS total_servers,
                    (SELECT COUNT(*) FROM servers WHERE status = 'ONLINE') AS online_servers,
                    (SELECT COUNT(*) FROM servers WHERE status = 'WARNING') AS warning_servers,
                    (SELECT COUNT(*) FROM service_containers WHERE status = 'RUNNING') AS running_containers,
                    (SELECT COUNT(*) FROM incidents WHERE status <> 'RESOLVED') AS open_incidents
                """;
        return jdbc.queryForObject(sql, (rs, rowNum) -> new DashboardKpi(
                rs.getLong("total_servers"),
                rs.getLong("online_servers"),
                rs.getLong("warning_servers"),
                rs.getLong("running_containers"),
                rs.getLong("open_incidents")
        ));
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        jdbc.update("DELETE FROM servers WHERE id = ?", id);
    }

    private void replaceServerTags(Long serverId, Server server) {
        jdbc.update("DELETE FROM server_tags WHERE server_id = ?", serverId);
        if (server.getTags() == null || server.getTags().isEmpty()) {
            return;
        }
        try {
            for (Tag tag : server.getTags()) {
                if (tag == null || tag.getId() == null) {
                    throw new BadRequestException("Tag and tag id cannot be null");
                }
                jdbc.update(
                        "INSERT INTO server_tags (server_id, tag_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                        serverId,
                        tag.getId()
                );
            }
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("One or more referenced tags do not exist");
        }
    }

    private void validateForCreate(Server server) {
        if (server == null) {
            throw new BadRequestException("Server cannot be null");
        }
        if (server.getId() != null) {
            throw new BadRequestException("New server id must be null");
        }
        validateCommonFields(server);
    }

    private void validateForUpdate(Server server) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        validateCommonFields(server);
    }

    private void validateCommonFields(Server server) {
        if (server.getName() == null || server.getName().isBlank()) {
            throw new BadRequestException("Server name cannot be blank");
        }
        if (server.getIpAddress() == null || server.getIpAddress().isBlank()) {
            throw new BadRequestException("Server IP address cannot be blank");
        }
        if (server.getCpuCores() <= 0) {
            throw new BadRequestException("CPU cores must be positive");
        }
        if (server.getTotalRamGb() <= 0) {
            throw new BadRequestException("Total RAM (GB) must be positive");
        }
        if (server.getTotalDiskGb() <= 0) {
            throw new BadRequestException("Total Disk (GB) must be positive");
        }
    }
}