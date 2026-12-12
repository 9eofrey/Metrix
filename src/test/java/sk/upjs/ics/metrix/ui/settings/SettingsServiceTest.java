package sk.upjs.ics.metrix.ui.settings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.security.AuthDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;
import sk.upjs.ics.metrix.users.UserRole;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettingsServiceTest extends AbstractTimescaleContainerTest {

    private UserPreferencesDao preferencesDao;
    private AuthDao authDao;
    private AppUserDao userDao;
    private ServerDao serverDao;
    private EventBus eventBus;
    private SettingsService settingsService;

    @BeforeEach
    void setUp() {
        preferencesDao = Factory.INSTANCE.getUserPreferencesDao();
        authDao = Factory.INSTANCE.getAuthDao();
        userDao = Factory.INSTANCE.getAppUserDao();
        serverDao = Factory.INSTANCE.getServerDao();
        eventBus = new EventBus();
        settingsService = new SettingsService(preferencesDao, authDao, userDao, serverDao, eventBus);
    }

    @Test
    void savePreferencesPersistsSettingsAndPublishesPollingIntervalEvent() {
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR, "Oper123!Metrix"));

        var intervalEvents = new ArrayList<MetrixEvent.PollingIntervalChanged>();
        eventBus.subscribe(MetrixEvent.PollingIntervalChanged.class, intervalEvents::add);

        UserPreferences saved = settingsService.savePreferences(operator, ThemeMode.LIGHT, AppLanguage.SK, 5);
        assertThat(saved.getTheme()).isEqualTo(ThemeMode.LIGHT);
        assertThat(saved.getLanguage()).isEqualTo(AppLanguage.SK);
        assertThat(saved.getPollIntervalSec()).isEqualTo(5);

        assertThat(intervalEvents).hasSize(1);
        assertThat(intervalEvents.get(0).intervalSeconds()).isEqualTo(5);

        UserPreferences reloaded = settingsService.loadPreferences(operator);
        assertThat(reloaded.getLanguage()).isEqualTo(AppLanguage.SK);
        assertThat(reloaded.getPollIntervalSec()).isEqualTo(5);
    }

    @Test
    void changeOwnPasswordValidatesStrengthMismatchAndUpdatesBcryptHash() throws AuthenticationException {
        var user = toPrincipal(createUser("matvii", "matvii@metrix.local", UserRole.OPERATOR, "OldPass123!"));

        assertThatThrownBy(() -> settingsService.changeOwnPassword(user, "OldPass123!", "NewPass123!", "Different1!"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> settingsService.changeOwnPassword(user, "OldPass123!", "weakpass", "weakpass"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> settingsService.changeOwnPassword(user, "WrongOld!", "NewStrong1!", "NewStrong1!"))
                .isInstanceOf(AuthenticationException.class);

        settingsService.changeOwnPassword(user, "OldPass123!", "NewStrong99!", "NewStrong99!");

        Principal authed = authDao.authenticate("matvii", "NewStrong99!");
        assertThat(authed.id()).isEqualTo(user.id());
    }

    @Test
    void adminUserCrudHashesPasswordResetsPasswordAndPreventsSelfLockout() throws AuthenticationException {
        var adminEntity = createUser("admin", "admin@metrix.local", UserRole.ADMIN, "Admin123!Metrix");
        var admin = toPrincipal(adminEntity);

        var draft = new AppUser();
        draft.setUsername("devops");
        draft.setEmail("DevOps@Metrix.Local");
        draft.setRole(UserRole.OPERATOR);
        draft.setActive(true);

        AppUser created = settingsService.createUser(admin, draft, "DevOps123!Pass");
        assertThat(created.getId()).isPositive();
        assertThat(created.getEmail()).isEqualTo("devops@metrix.local");
        assertThat(authDao.authenticate("devops", "DevOps123!Pass").id()).isEqualTo(created.getId());

        settingsService.resetUserPassword(admin, created.getId(), "ResetPass99!");
        assertThat(authDao.authenticate("devops", "ResetPass99!").id()).isEqualTo(created.getId());

        adminEntity.setActive(false);
        assertThatThrownBy(() -> settingsService.updateUser(admin, adminEntity))
                .isInstanceOf(BadRequestException.class);

        adminEntity.setActive(true);
        adminEntity.setRole(UserRole.VIEWER);
        assertThatThrownBy(() -> settingsService.updateUser(admin, adminEntity))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> settingsService.deleteUser(admin, admin.id()))
                .isInstanceOf(BadRequestException.class);

        settingsService.deleteUser(admin, created.getId());
        assertThat(settingsService.loadAllUsers(admin)).hasSize(1);
    }

    @Test
    void serverAccessManagementGrantsUpsertsAndRevokesPerServer() {
        var admin = toPrincipal(createUser("admin", "admin@metrix.local", UserRole.ADMIN, "Admin123!Metrix"));
        var operator = createUser("op", "op@metrix.local", UserRole.OPERATOR, "Oper123!Metrix");

        var s1 = createServer("proxmox-01", "10.10.0.1");
        var s2 = createServer("db-01", "10.10.0.2");

        Map<Long, AccessLevel> initialGrant = new LinkedHashMap<>();
        initialGrant.put(s1.getId(), AccessLevel.MANAGE);
        initialGrant.put(s2.getId(), AccessLevel.READ_ONLY);
        settingsService.saveServerAccessForUser(admin, operator.getId(), initialGrant);

        List<ServerAccessEntry> loaded = settingsService.loadServerAccessForUser(admin, operator.getId());
        assertThat(loaded).hasSize(2);
        assertThat(loaded.stream().filter(e -> e.server().getId().equals(s1.getId())).findFirst().orElseThrow().accessLevel())
                .isEqualTo(AccessLevel.MANAGE);
        assertThat(loaded.stream().filter(e -> e.server().getId().equals(s2.getId())).findFirst().orElseThrow().accessLevel())
                .isEqualTo(AccessLevel.READ_ONLY);

        Map<Long, AccessLevel> updatedGrant = new LinkedHashMap<>();
        updatedGrant.put(s1.getId(), AccessLevel.READ_ONLY);
        updatedGrant.put(s2.getId(), null);
        settingsService.saveServerAccessForUser(admin, operator.getId(), updatedGrant);

        assertThat(serverDao.findAccessibleByUser(operator.getId()))
                .extracting(Server::getId)
                .containsExactly(s1.getId());
    }

    @Test
    void nonAdminCannotPerformUserManagementOperations() {
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR, "Oper123!Metrix"));

        assertThatThrownBy(() -> settingsService.loadAllUsers(operator))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> settingsService.resetUserPassword(operator, operator.id(), "NewPass123!"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> settingsService.deleteUser(operator, 999L))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void settingsViewFxmlExistsOnClasspath() {
        assertThat(SettingsServiceTest.class.getResource("/fxml/SettingsView.fxml")).isNotNull();
    }

    private Server createServer(String name, String ip) {
        var s = new Server();
        s.setName(name);
        s.setIpAddress(ip);
        s.setCpuCores(4);
        s.setTotalRamGb(16);
        s.setTotalDiskGb(500);
        s.setStatus(ServerStatus.ONLINE);
        s.setPollingEnabled(true);
        return serverDao.create(s);
    }

    private AppUser createUser(String username, String email, UserRole role, String rawPassword) {
        var user = new AppUser();
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setActive(true);
        return userDao.create(user, BCrypt.hashpw(rawPassword, BCrypt.gensalt(4)));
    }

    private Principal toPrincipal(AppUser user) {
        return new Principal(user.getId(), user.getUsername(), user.getEmail(), user.getRole());
    }
}