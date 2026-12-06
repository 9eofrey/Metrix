package sk.upjs.ics.metrix.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;
import sk.upjs.ics.metrix.users.UserRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginServiceTest extends AbstractTimescaleContainerTest {

    private AppUserDao userDao;
    private UserPreferencesDao preferencesDao;
    private LoginService loginService;

    @BeforeEach
    void setUp() {
        userDao = Factory.INSTANCE.getAppUserDao();
        preferencesDao = Factory.INSTANCE.getUserPreferencesDao();
        loginService = Factory.INSTANCE.getLoginService();
        Auth.INSTANCE.logout();
    }

    @AfterEach
    void tearDown() {
        Auth.INSTANCE.logout();
    }

    @Test
    void loginAuthenticatesLoadsSavedPreferencesAndSetsActiveSession() throws AuthenticationException {
        var user = createUser("viewer", "viewer@metrix.local", UserRole.VIEWER, true, "View123!Metrix");

        var prefs = new UserPreferences();
        prefs.setUserId(user.getId());
        prefs.setTheme(ThemeMode.LIGHT);
        prefs.setLanguage(AppLanguage.UA);
        prefs.setPollIntervalSec(5);
        preferencesDao.save(prefs);

        LoginResult result = loginService.login("viewer", "View123!Metrix");

        assertThat(result.principal().id()).isEqualTo(user.getId());
        assertThat(result.principal().role()).isEqualTo(UserRole.VIEWER);
        assertThat(result.preferences().getTheme()).isEqualTo(ThemeMode.LIGHT);
        assertThat(result.preferences().getLanguage()).isEqualTo(AppLanguage.UA);
        assertThat(result.preferences().getPollIntervalSec()).isEqualTo(5);
        assertThat(Auth.INSTANCE.isAuthenticated()).isTrue();
        assertThat(Auth.INSTANCE.getPrincipal()).isEqualTo(result.principal());
    }

    @Test
    void loginFallsBackToDefaultPreferencesWhenRowIsMissing() throws AuthenticationException {
        var user = createUser("noprefs", "noprefs@metrix.local", UserRole.OPERATOR, true, "Oper123!Metrix");
        jdbc().update("DELETE FROM user_preferences WHERE user_id = ?", user.getId());

        LoginResult result = loginService.login("noprefs@metrix.local", "Oper123!Metrix");

        assertThat(result.preferences().getTheme()).isEqualTo(ThemeMode.DARK);
        assertThat(result.preferences().getLanguage()).isEqualTo(AppLanguage.EN);
        assertThat(result.preferences().getPollIntervalSec()).isEqualTo(2);
    }

    @Test
    void loginFailureLeavesSessionUnauthenticated() {
        createUser("admin", "admin@metrix.local", UserRole.ADMIN, true, "Admin123!Metrix");

        assertThatThrownBy(() -> loginService.login("admin", "WrongPassword"))
                .isInstanceOf(AuthenticationException.class);
        assertThat(Auth.INSTANCE.isAuthenticated()).isFalse();
    }

    @Test
    void logoutClearsActiveSession() throws AuthenticationException {
        createUser("admin", "admin@metrix.local", UserRole.ADMIN, true, "Admin123!Metrix");
        loginService.login("admin", "Admin123!Metrix");
        assertThat(Auth.INSTANCE.isAuthenticated()).isTrue();

        loginService.logout();
        assertThat(Auth.INSTANCE.isAuthenticated()).isFalse();
        assertThat(Auth.INSTANCE.getPrincipal()).isNull();
    }

    @Test
    void loginViewFxmlExistsOnClasspath() {
        assertThat(LoginServiceTest.class.getResource("/fxml/LoginView.fxml")).isNotNull();
    }

    private AppUser createUser(String username, String email, UserRole role, boolean active, String rawPassword) {
        var user = new AppUser();
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setActive(active);
        return userDao.create(user, BCrypt.hashpw(rawPassword, BCrypt.gensalt(4)));
    }
}