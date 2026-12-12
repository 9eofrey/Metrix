package sk.upjs.ics.metrix.users;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.util.List;
import java.util.Set;

public class PostgresUserPreferencesDao implements UserPreferencesDao {

    private static final Set<Integer> ALLOWED_POLL_INTERVALS = Set.of(1, 2, 5);

    private final JdbcOperations jdbc;

    private final RowMapper<UserPreferences> rowMapper = (rs, rowNum) -> UserPreferences.fromResultSet(rs);

    public PostgresUserPreferencesDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UserPreferences findByUserId(Long userId) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        String sql = "SELECT user_id, theme, language, poll_interval_sec, updated_at FROM user_preferences WHERE user_id = ?";
        List<UserPreferences> results = jdbc.query(sql, rowMapper, userId);
        if (results.isEmpty()) {
            throw new NotFoundException("Preferences for user id " + userId + " not found");
        }
        return results.get(0);
    }

    @Override
    public UserPreferences save(UserPreferences preferences) {
        if (preferences == null || preferences.getUserId() == null) {
            throw new BadRequestException("Preferences and userId cannot be null");
        }
        if (!ALLOWED_POLL_INTERVALS.contains(preferences.getPollIntervalSec())) {
            throw new BadRequestException("Poll interval must be 1, 2, or 5 seconds");
        }

        ThemeMode theme = (preferences.getTheme() != null) ? preferences.getTheme() : ThemeMode.DARK;
        AppLanguage language = (preferences.getLanguage() != null) ? preferences.getLanguage() : AppLanguage.EN;

        try {
            jdbc.update(
                    """
                    INSERT INTO user_preferences (user_id, theme, language, poll_interval_sec)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT (user_id)
                    DO UPDATE SET
                        theme = EXCLUDED.theme,
                        language = EXCLUDED.language,
                        poll_interval_sec = EXCLUDED.poll_interval_sec
                    """,
                    preferences.getUserId(),
                    theme.name(),
                    language.name(),
                    preferences.getPollIntervalSec()
            );
        } catch (DataIntegrityViolationException e) {
            throw new NotFoundException("User with id " + preferences.getUserId() + " not found");
        }

        return findByUserId(preferences.getUserId());
    }
}