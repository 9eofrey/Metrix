package sk.upjs.ics.metrix.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.users.UserRole;

import java.util.List;

public class PostgresAuthDao implements AuthDao {

    private static final Logger log = LoggerFactory.getLogger(PostgresAuthDao.class);
    private static final int MIN_PASSWORD_LENGTH = 8;

    private record AuthRecord(Principal principal, String passwordHash, boolean active) {
    }

    private final JdbcOperations jdbc;

    private final RowMapper<AuthRecord> rowMapper = (rs, rowNum) -> {
        var principal = new Principal(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("email"),
                UserRole.valueOf(rs.getString("role"))
        );
        return new AuthRecord(
                principal,
                rs.getString("password_hash"),
                rs.getBoolean("is_active")
        );
    };

    public PostgresAuthDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Principal authenticate(String usernameOrEmail, String rawPassword) throws AuthenticationException {
        if (usernameOrEmail == null || usernameOrEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            throw new AuthenticationException("Invalid credentials.");
        }

        String login = usernameOrEmail.trim();
        String sql = """
                SELECT id, username, email, role, is_active, password_hash
                FROM app_users
                WHERE username = ? OR LOWER(email) = LOWER(?)
                """;

        List<AuthRecord> records = jdbc.query(sql, rowMapper, login, login);
        if (records.size() > 1) {
            throw new IllegalStateException("Multiple users matched the provided login identifier");
        }
        if (records.isEmpty()) {
            log.atInfo().addKeyValue("op", "authenticate").addKeyValue("outcome", "not_found")
                    .log("Authentication failed");
            throw new AuthenticationException("Invalid credentials.");
        }

        AuthRecord record = records.get(0);
        if (!record.active()) {
            log.atInfo().addKeyValue("op", "authenticate").addKeyValue("userId", record.principal().id())
                    .addKeyValue("outcome", "inactive").log("Authentication rejected for inactive user");
            throw new AuthenticationException("Account is deactivated.");
        }

        boolean matches = BCrypt.checkpw(rawPassword, record.passwordHash());
        if (!matches) {
            log.atInfo().addKeyValue("op", "authenticate").addKeyValue("userId", record.principal().id())
                    .addKeyValue("outcome", "wrong_password").log("Authentication failed");
            throw new AuthenticationException("Invalid credentials.");
        }

        log.atInfo().addKeyValue("op", "authenticate").addKeyValue("userId", record.principal().id())
                .addKeyValue("role", record.principal().role().name()).log("User authenticated");
        return record.principal();
    }

    @Override
    public void changePassword(Long userId, String currentRawPassword, String newRawPassword) throws AuthenticationException {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        if (currentRawPassword == null || currentRawPassword.isBlank()) {
            throw new AuthenticationException("Current password is incorrect.");
        }
        if (newRawPassword == null || newRawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new BadRequestException("New password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }

        List<String> hashes = jdbc.query(
                "SELECT password_hash FROM app_users WHERE id = ?",
                (rs, rowNum) -> rs.getString("password_hash"),
                userId
        );
        if (hashes.isEmpty()) {
            throw new NotFoundException("User with id " + userId + " not found");
        }

        if (!BCrypt.checkpw(currentRawPassword, hashes.get(0))) {
            log.atInfo().addKeyValue("op", "changePassword").addKeyValue("userId", userId)
                    .addKeyValue("outcome", "wrong_current_password").log("Password change rejected");
            throw new AuthenticationException("Current password is incorrect.");
        }

        String newHash = BCrypt.hashpw(newRawPassword, BCrypt.gensalt(10));
        jdbc.update("UPDATE app_users SET password_hash = ? WHERE id = ?", newHash, userId);

        log.atInfo().addKeyValue("op", "changePassword").addKeyValue("userId", userId)
                .log("User password updated");
    }
}