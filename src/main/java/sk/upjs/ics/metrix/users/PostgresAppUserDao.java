package sk.upjs.ics.metrix.users;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.util.List;
import java.util.Optional;

public class PostgresAppUserDao implements AppUserDao {

    private static final String SELECT_COLUMNS = "id, username, email, role, is_active, created_at";

    private final JdbcOperations jdbc;

    private final RowMapper<AppUser> rowMapper = (rs, rowNum) -> AppUser.fromResultSet(rs);

    public PostgresAppUserDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<AppUser> findAll() {
        String sql = "SELECT " + SELECT_COLUMNS + " FROM app_users ORDER BY username ASC";
        return jdbc.query(sql, rowMapper);
    }

    @Override
    public AppUser findById(Long id) {
        if (id == null) {
            throw new BadRequestException("User id cannot be null");
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM app_users WHERE id = ?";
        List<AppUser> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("User with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public Optional<AppUser> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM app_users WHERE username = ?";
        List<AppUser> results = jdbc.query(sql, rowMapper, username.trim());
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    @Override
    public AppUser create(AppUser user, String passwordHash) {
        validateForCreate(user, passwordHash);

        String username = user.getUsername().trim();
        String email = user.getEmail().trim().toLowerCase();
        UserRole role = (user.getRole() != null) ? user.getRole() : UserRole.OPERATOR;

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        """
                        INSERT INTO app_users (username, email, password_hash, role, is_active)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        new String[]{"id"}
                );
                ps.setString(1, username);
                ps.setString(2, email);
                ps.setString(3, passwordHash);
                ps.setString(4, role.name());
                ps.setBoolean(5, user.isActive());
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("User with username '" + username + "' or email '" + email + "' already exists");
        }

        long id = keyHolder.getKey().longValue();
        jdbc.update("INSERT INTO user_preferences (user_id) VALUES (?) ON CONFLICT DO NOTHING", id);
        return findById(id);
    }

    @Override
    public AppUser update(AppUser user) {
        validateForUpdate(user);

        String username = user.getUsername().trim();
        String email = user.getEmail().trim().toLowerCase();
        UserRole role = (user.getRole() != null) ? user.getRole() : UserRole.OPERATOR;

        int affected;
        try {
            affected = jdbc.update(
                    """
                    UPDATE app_users
                    SET username = ?, email = ?, role = ?, is_active = ?
                    WHERE id = ?
                    """,
                    username,
                    email,
                    role.name(),
                    user.isActive(),
                    user.getId()
            );
        } catch (DuplicateKeyException e) {
            throw new ConflictException("User with username '" + username + "' or email '" + email + "' already exists");
        }

        if (affected == 0) {
            throw new NotFoundException("User with id " + user.getId() + " not found");
        }
        return findById(user.getId());
    }

    @Override
    public void updatePasswordHash(Long userId, String newPasswordHash) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        if (newPasswordHash == null || newPasswordHash.isBlank()) {
            throw new BadRequestException("Password hash cannot be blank");
        }
        int affected = jdbc.update(
                "UPDATE app_users SET password_hash = ? WHERE id = ?",
                newPasswordHash,
                userId
        );
        if (affected == 0) {
            throw new NotFoundException("User with id " + userId + " not found");
        }
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("User id cannot be null");
        }
        jdbc.update("DELETE FROM app_users WHERE id = ?", id);
    }

    private void validateForCreate(AppUser user, String passwordHash) {
        if (user == null) {
            throw new BadRequestException("User cannot be null");
        }
        if (user.getId() != null) {
            throw new BadRequestException("New user id must be null");
        }
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new BadRequestException("Password hash cannot be blank");
        }
        validateCommonFields(user);
    }

    private void validateForUpdate(AppUser user) {
        if (user == null || user.getId() == null) {
            throw new BadRequestException("User and user id cannot be null");
        }
        validateCommonFields(user);
    }

    private void validateCommonFields(AppUser user) {
        if (user.getUsername() == null || user.getUsername().isBlank()) {
            throw new BadRequestException("Username cannot be blank");
        }
        if (user.getEmail() == null || user.getEmail().isBlank() || !user.getEmail().contains("@")) {
            throw new BadRequestException("Valid email is required");
        }
    }
}