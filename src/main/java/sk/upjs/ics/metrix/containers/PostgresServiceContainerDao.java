package sk.upjs.ics.metrix.containers;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.sql.Types;
import java.util.List;

public class PostgresServiceContainerDao implements ServiceContainerDao {

    private static final String DEFAULT_IMAGE = "alpine:latest";
    private static final String SELECT_COLUMNS = "id, server_id, name, image, port, status, updated_at";

    private final JdbcOperations jdbc;

    private final RowMapper<ServiceContainer> rowMapper = (rs, rowNum) -> ServiceContainer.fromResultSet(rs);

    public PostgresServiceContainerDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ServiceContainer> findAll() {
        String sql = "SELECT " + SELECT_COLUMNS + " FROM service_containers ORDER BY server_id ASC, name ASC";
        return jdbc.query(sql, rowMapper);
    }

    @Override
    public List<ServiceContainer> findByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM service_containers WHERE server_id = ? ORDER BY name ASC";
        return jdbc.query(sql, rowMapper, serverId);
    }

    @Override
    public ServiceContainer findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Container id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM service_containers WHERE id = ?";
        List<ServiceContainer> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("Service container with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public ServiceContainer create(ServiceContainer container) {
        validateForCreate(container);

        String name = container.getName().trim();
        String image = normalizeImage(container.getImage());
        ContainerStatus status = (container.getStatus() != null) ? container.getStatus() : ContainerStatus.STOPPED;

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        """
                        INSERT INTO service_containers (server_id, name, image, port, status)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        new String[]{"id"}
                );
                ps.setLong(1, container.getServerId());
                ps.setString(2, name);
                ps.setString(3, image);
                if (container.getPort() != null) {
                    ps.setInt(4, container.getPort());
                } else {
                    ps.setNull(4, Types.INTEGER);
                }
                ps.setString(5, status.name());
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Container with the same name or port already exists on this server");
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or constraint violation: " + e.getMostSpecificCause().getMessage());
        }

        long id = keyHolder.getKey().longValue();
        return findById(id);
    }

    @Override
    public ServiceContainer update(ServiceContainer container) {
        validateForUpdate(container);

        String name = container.getName().trim();
        String image = normalizeImage(container.getImage());
        ContainerStatus status = (container.getStatus() != null) ? container.getStatus() : ContainerStatus.STOPPED;

        int affected;
        try {
            affected = jdbc.update(
                    """
                    UPDATE service_containers
                    SET server_id = ?, name = ?, image = ?, port = ?, status = ?
                    WHERE id = ?
                    """,
                    container.getServerId(),
                    name,
                    image,
                    container.getPort(),
                    status.name(),
                    container.getId()
            );
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Container with the same name or port already exists on this server");
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Invalid server reference or constraint violation: " + e.getMostSpecificCause().getMessage());
        }

        if (affected == 0) {
            throw new NotFoundException("Service container with id " + container.getId() + " not found");
        }
        return findById(container.getId());
    }

    @Override
    public void updateStatus(Long id, ContainerStatus status) {
        if (id == null || status == null) {
            throw new BadRequestException("Container id and status cannot be null");
        }
        int affected = jdbc.update(
                "UPDATE service_containers SET status = ? WHERE id = ?",
                status.name(),
                id
        );
        if (affected == 0) {
            throw new NotFoundException("Service container with id " + id + " not found");
        }
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Container id cannot be null");
        }
        jdbc.update("DELETE FROM service_containers WHERE id = ?", id);
    }

    private void validateForCreate(ServiceContainer container) {
        if (container == null) {
            throw new BadRequestException("Service container cannot be null");
        }
        if (container.getId() != null) {
            throw new BadRequestException("New service container id must be null");
        }
        validateCommonFields(container);
    }

    private void validateForUpdate(ServiceContainer container) {
        if (container == null || container.getId() == null) {
            throw new BadRequestException("Service container and id cannot be null");
        }
        validateCommonFields(container);
    }

    private void validateCommonFields(ServiceContainer container) {
        if (container.getServerId() == null) {
            throw new BadRequestException("Container serverId cannot be null");
        }
        if (container.getName() == null || container.getName().isBlank()) {
            throw new BadRequestException("Container name cannot be blank");
        }
        if (container.getPort() != null && (container.getPort() < 1 || container.getPort() > 65535)) {
            throw new BadRequestException("Container port must be between 1 and 65535");
        }
    }

    private String normalizeImage(String rawImage) {
        return (rawImage == null || rawImage.isBlank()) ? DEFAULT_IMAGE : rawImage.trim();
    }
}