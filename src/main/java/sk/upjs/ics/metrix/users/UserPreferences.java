package sk.upjs.ics.metrix.users;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

@Data
public class UserPreferences {
    private Long userId;
    private ThemeMode theme = ThemeMode.DARK;
    private AppLanguage language = AppLanguage.EN;
    private int pollIntervalSec = 2;
    private Instant updatedAt;

    public static UserPreferences fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static UserPreferences fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long userId = rs.getLong(aliasPrefix + "user_id");
        if (rs.wasNull()) {
            return null;
        }

        var prefs = new UserPreferences();
        prefs.setUserId(userId);

        String rawTheme = rs.getString(aliasPrefix + "theme");
        prefs.setTheme(rawTheme != null ? ThemeMode.valueOf(rawTheme) : ThemeMode.DARK);

        String rawLang = rs.getString(aliasPrefix + "language");
        prefs.setLanguage(rawLang != null ? AppLanguage.valueOf(rawLang) : AppLanguage.EN);

        prefs.setPollIntervalSec(rs.getInt(aliasPrefix + "poll_interval_sec"));

        Timestamp updatedTs = rs.getTimestamp(aliasPrefix + "updated_at");
        prefs.setUpdatedAt(updatedTs != null ? updatedTs.toInstant() : null);

        return prefs;
    }
}