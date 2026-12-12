package sk.upjs.ics.metrix.users;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

@Data
public class AppUser {
    private Long id;
    private String username;
    private String email;
    private UserRole role;
    private boolean active;
    private Instant createdAt;

    public static AppUser fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static AppUser fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var user = new AppUser();
        user.setId(id);
        user.setUsername(rs.getString(aliasPrefix + "username"));
        user.setEmail(rs.getString(aliasPrefix + "email"));

        String rawRole = rs.getString(aliasPrefix + "role");
        user.setRole(rawRole != null ? UserRole.valueOf(rawRole) : UserRole.OPERATOR);

        user.setActive(rs.getBoolean(aliasPrefix + "is_active"));

        Timestamp createdTs = rs.getTimestamp(aliasPrefix + "created_at");
        user.setCreatedAt(createdTs != null ? createdTs.toInstant() : null);

        return user;
    }
}