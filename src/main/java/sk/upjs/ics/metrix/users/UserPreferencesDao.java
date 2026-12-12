package sk.upjs.ics.metrix.users;

public interface UserPreferencesDao {

    UserPreferences findByUserId(Long userId);

    UserPreferences save(UserPreferences preferences);
}