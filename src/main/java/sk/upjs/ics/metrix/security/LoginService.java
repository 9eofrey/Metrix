package sk.upjs.ics.metrix.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;

import java.util.Objects;

public class LoginService {

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);

    private final AuthDao authDao;
    private final UserPreferencesDao preferencesDao;

    public LoginService(AuthDao authDao, UserPreferencesDao preferencesDao) {
        this.authDao = Objects.requireNonNull(authDao, "authDao cannot be null");
        this.preferencesDao = Objects.requireNonNull(preferencesDao, "preferencesDao cannot be null");
    }

    public LoginResult login(String usernameOrEmail, String rawPassword) throws AuthenticationException {
        Principal principal = authDao.authenticate(usernameOrEmail, rawPassword);
        UserPreferences preferences = loadPreferencesOrDefault(principal.id());
        Auth.INSTANCE.setPrincipal(principal);
        return new LoginResult(principal, preferences);
    }

    public void logout() {
        Principal current = Auth.INSTANCE.getPrincipal();
        if (current != null) {
            log.atInfo().addKeyValue("op", "logout").addKeyValue("userId", current.id())
                    .log("User logged out");
        }
        Auth.INSTANCE.logout();
    }

    private UserPreferences loadPreferencesOrDefault(Long userId) {
        try {
            return preferencesDao.findByUserId(userId);
        } catch (NotFoundException e) {
            log.atWarn().addKeyValue("userId", userId)
                    .log("User preferences not found; using defaults");
            var defaults = new UserPreferences();
            defaults.setUserId(userId);
            defaults.setTheme(ThemeMode.DARK);
            defaults.setLanguage(AppLanguage.EN);
            defaults.setPollIntervalSec(2);
            return defaults;
        }
    }
}