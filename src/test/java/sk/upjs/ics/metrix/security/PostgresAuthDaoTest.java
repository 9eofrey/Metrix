package sk.upjs.ics.metrix.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresAuthDaoTest extends AbstractTimescaleContainerTest {

    private AppUserDao userDao;
    private AuthDao authDao;

    @BeforeEach
    void setUp() {
        userDao = Factory.INSTANCE.getAppUserDao();
        authDao = Factory.INSTANCE.getAuthDao();
        Auth.INSTANCE.logout();
    }

    @Test
    void authenticateByUsernameAndEmailReturnsPrincipal() throws AuthenticationException {
        var admin = createUser("admin", "admin@metrix.local", UserRole.ADMIN, true, "Admin123!Metrix");

        Principal byUsername = authDao.authenticate("admin", "Admin123!Metrix");
        assertThat(byUsername.id()).isEqualTo(admin.getId());
        assertThat(byUsername.username()).isEqualTo("admin");
        assertThat(byUsername.isAdmin()).isTrue();
        assertThat(byUsername.canOperate()).isTrue();

        Principal byEmail = authDao.authenticate("ADMIN@metrix.local", "Admin123!Metrix");
        assertThat(byEmail.id()).isEqualTo(admin.getId());

        Auth.INSTANCE.setPrincipal(byUsername);
        assertThat(Auth.INSTANCE.isAuthenticated()).isTrue();
        Auth.INSTANCE.logout();
        assertThat(Auth.INSTANCE.isAuthenticated()).isFalse();
    }

    @Test
    void authenticateRejectsWrongPasswordUnknownUserAndBlankInputs() {
        createUser("operator", "op@metrix.local", UserRole.OPERATOR, true, "Oper123!Metrix");

        assertThatThrownBy(() -> authDao.authenticate("operator", "WrongPassword"))
                .isInstanceOf(AuthenticationException.class);
        assertThatThrownBy(() -> authDao.authenticate("unknown", "Oper123!Metrix"))
                .isInstanceOf(AuthenticationException.class);
        assertThatThrownBy(() -> authDao.authenticate("   ", "Oper123!Metrix"))
                .isInstanceOf(AuthenticationException.class);
    }

    @Test
    void authenticateRejectsDeactivatedAccount() {
        createUser("disabled", "disabled@metrix.local", UserRole.VIEWER, false, "View123!Metrix");

        assertThatThrownBy(() -> authDao.authenticate("disabled", "View123!Metrix"))
                .isInstanceOf(AuthenticationException.class)
                .hasMessageContaining("deactivated");
    }

    @Test
    void changePasswordUpdatesBcryptHashAndRejectsInvalidAttempt() throws AuthenticationException {
        var user = createUser("matvii", "matvii@metrix.local", UserRole.OPERATOR, true, "OldPass123!");

        assertThatThrownBy(() -> authDao.changePassword(user.getId(), "WrongOld!", "NewPass123!"))
                .isInstanceOf(AuthenticationException.class);

        assertThatThrownBy(() -> authDao.changePassword(user.getId(), "OldPass123!", "short"))
                .isInstanceOf(BadRequestException.class);

        authDao.changePassword(user.getId(), "OldPass123!", "NewStrongPass99!");

        assertThatThrownBy(() -> authDao.authenticate("matvii", "OldPass123!"))
                .isInstanceOf(AuthenticationException.class);

        Principal principal = authDao.authenticate("matvii", "NewStrongPass99!");
        assertThat(principal.id()).isEqualTo(user.getId());
    }

    private AppUser createUser(String username, String email, UserRole role, boolean active, String rawPassword) {
        var user = new AppUser();
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setActive(active);
        String hash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(4));
        return userDao.create(user, hash);
    }
}