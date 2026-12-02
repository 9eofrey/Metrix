package sk.upjs.ics.metrix.locations;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.util.List;

public class PostgresLocationDao implements LocationDao {

    private final JdbcOperations jdbc;

    private final RowMapper<Location> rowMapper = (rs, rowNum) -> Location.fromResultSet(rs);

    public PostgresLocationDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Location> findAll() {
        String sql = "SELECT id, name, room_number, description FROM locations ORDER BY name ASC";
        return jdbc.query(sql, rowMapper);
    }

    @Override
    public Location findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Location id cannot be null");
        }
        String sql = "SELECT id, name, room_number, description FROM locations WHERE id = ?";
        List<Location> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("Location with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public Location create(Location location) {
        validateForCreate(location);
        String name = location.getName().trim();
        var keyHolder = new GeneratedKeyHolder();

        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        "INSERT INTO locations (name, room_number, description) VALUES (?, ?, ?)",
                        new String[]{"id"}
                );
                ps.setString(1, name);
                ps.setString(2, location.getRoomNumber());
                ps.setString(3, location.getDescription());
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Location with name '" + name + "' already exists");
        }

        long id = keyHolder.getKey().longValue();
        return findById(id);
    }

    @Override
    public Location update(Location location) {
        validateForUpdate(location);
        String name = location.getName().trim();

        int affected;
        try {
            affected = jdbc.update(
                    "UPDATE locations SET name = ?, room_number = ?, description = ? WHERE id = ?",
                    name,
                    location.getRoomNumber(),
                    location.getDescription(),
                    location.getId()
            );
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Location with name '" + name + "' already exists");
        }

        if (affected == 0) {
            throw new NotFoundException("Location with id " + location.getId() + " not found");
        }
        return findById(location.getId());
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Location id cannot be null");
        }
        jdbc.update("DELETE FROM locations WHERE id = ?", id);
    }

    private void validateForCreate(Location location) {
        if (location == null) {
            throw new BadRequestException("Location cannot be null");
        }
        if (location.getId() != null) {
            throw new BadRequestException("New location id must be null");
        }
        if (location.getName() == null || location.getName().isBlank()) {
            throw new BadRequestException("Location name cannot be blank");
        }
    }

    private void validateForUpdate(Location location) {
        if (location == null) {
            throw new BadRequestException("Location cannot be null");
        }
        if (location.getId() == null) {
            throw new BadRequestException("Location id cannot be null");
        }
        if (location.getName() == null || location.getName().isBlank()) {
            throw new BadRequestException("Location name cannot be blank");
        }
    }
}