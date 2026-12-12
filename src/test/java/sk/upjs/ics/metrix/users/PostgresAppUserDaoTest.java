package sk.upjs.ics.metrix.users;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresAppUserDaoTest extends AbstractTimescaleContainerTest {

    private AppUserDao userDao;
    private UserPreferencesDao prefsDao;

    @BeforeEach
    void setUp() {
        userDao = Factory.INSTANCE.getAppUserDao();
        prefsDao = Factory.INSTANCE.getUserPreferencesDao();
    }

    @Test
    void createInitializesDefaultPreferencesAndSupportsFindOperations() {
        var alice = buildUser("alice", "Alice@Metrix.Local", UserRole.ADMIN, true);
        var bob = buildUser("bob", "bob@metrix.local", UserRole.OPERATOR, true);

        var createdAlice = userDao.create(alice, BCrypt.hashpw("Secret123!", BCrypt.gensalt(4)));
        userDao.create(bob, BCrypt.hashpw("Secret123!", BCrypt.gensalt(4)));

        assertThat(createdAlice.getId()).isPositive();
        assertThat(createdAlice.getEmail()).isEqualTo("alice@metrix.local");
        assertThat(createdAlice.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(createdAlice.isActive()).isTrue();
        assertThat(createdAlice.getCreatedAt()).isNotNull();

        assertThat(userDao.findAll()).extracting(AppUser::getUsername)
                .containsExactly("alice", "bob");
        assertThat(userDao.findByUsername("alice")).isPresent();
        assertThat(userDao.findByUsername("ghost")).isEmpty();

        var prefs = prefsDao.findByUserId(createdAlice.getId());
        assertThat(prefs.getTheme()).isEqualTo(ThemeMode.DARK);
        assertThat(prefs.getLanguage()).isEqualTo(AppLanguage.EN);
        assertThat(prefs.getPollIntervalSec()).isEqualTo(2);
    }

    @Test
    void rejectsDuplicateUsernameOrEmailAndInvalidInputs() {
        String hash = BCrypt.hashpw("Secret123!", BCrypt.gensalt(4));
        userDao.create(buildUser("admin", "admin@metrix.local", UserRole.ADMIN, true), hash);

        assertThatThrownBy(() -> userDao.create(buildUser("admin", "other@metrix.local", UserRole.VIEWER, true), hash))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> userDao.create(buildUser("other", "ADMIN@metrix.local", UserRole.VIEWER, true), hash))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> userDao.create(buildUser("bad", "not-an-email", UserRole.VIEWER, true), hash))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> userDao.create(buildUser("nohash", "nohash@metrix.local", UserRole.VIEWER, true), "   "))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateUserAndDeleteCascadesPreferences() {
        var created = userDao.create(
                buildUser("op1", "op1@metrix.local", UserRole.OPERATOR, true),
                BCrypt.hashpw("Secret123!", BCrypt.gensalt(4))
        );

        created.setUsername("op1-renamed");
        created.setRole(UserRole.VIEWER);
        created.setActive(false);

        var updated = userDao.update(created);
        assertThat(updated.getUsername()).isEqualTo("op1-renamed");
        assertThat(updated.getRole()).isEqualTo(UserRole.VIEWER);
        assertThat(updated.isActive()).isFalse();

        userDao.delete(updated.getId());
        assertThatThrownBy(() -> userDao.findById(updated.getId()))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> prefsDao.findByUserId(updated.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void saveUserPreferencesUpdatesExistingAndValidatesInterval() {
        var user = userDao.create(
                buildUser("prefs-user", "prefs@metrix.local", UserRole.OPERATOR, true),
                BCrypt.hashpw("Secret123!", BCrypt.gensalt(4))
        );

        var prefs = new UserPreferences();
        prefs.setUserId(user.getId());
        prefs.setTheme(ThemeMode.LIGHT);
        prefs.setLanguage(AppLanguage.UA);
        prefs.setPollIntervalSec(5);

        var saved = prefsDao.save(prefs);
        assertThat(saved.getTheme()).isEqualTo(ThemeMode.LIGHT);
        assertThat(saved.getLanguage()).isEqualTo(AppLanguage.UA);
        assertThat(saved.getPollIntervalSec()).isEqualTo(5);

        prefs.setPollIntervalSec(3); // дозволено лише 1, 2 або 5
        assertThatThrownBy(() -> prefsDao.save(prefs))
                .isInstanceOf(BadRequestException.class);

        var unknownUserPrefs = new UserPreferences();
        unknownUserPrefs.setUserId(9999L);
        unknownUserPrefs.setPollIntervalSec(1);
        assertThatThrownBy(() -> prefsDao.save(unknownUserPrefs))
                .isInstanceOf(NotFoundException.class);
    }

    private AppUser buildUser(String username, String email, UserRole role, boolean active) {
        var user = new AppUser();
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setActive(active);
        return user;
    }
}