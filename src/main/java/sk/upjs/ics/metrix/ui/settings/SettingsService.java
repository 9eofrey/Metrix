package sk.upjs.ics.metrix.ui.settings;

import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.engine.Validators;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.security.AuthDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;
import sk.upjs.ics.metrix.users.UserRole;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class SettingsService {

    private final UserPreferencesDao preferencesDao;
    private final AuthDao authDao;
    private final AppUserDao appUserDao;
    private final ServerDao serverDao;
    private final EventBus eventBus;

    public SettingsService(
            UserPreferencesDao preferencesDao,
            AuthDao authDao,
            AppUserDao appUserDao,
            ServerDao serverDao,
            EventBus eventBus
    ) {
        this.preferencesDao = Objects.requireNonNull(preferencesDao, "preferencesDao cannot be null");
        this.authDao = Objects.requireNonNull(authDao, "authDao cannot be null");
        this.appUserDao = Objects.requireNonNull(appUserDao, "appUserDao cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    public UserPreferences loadPreferences(Principal principal) {
        requirePrincipal(principal);
        try {
            return preferencesDao.findByUserId(principal.id());
        } catch (NotFoundException e) {
            var defaults = new UserPreferences();
            defaults.setUserId(principal.id());
            defaults.setTheme(ThemeMode.DARK);
            defaults.setLanguage(AppLanguage.EN);
            defaults.setPollIntervalSec(2);
            return defaults;
        }
    }

    public UserPreferences savePreferences(
            Principal principal,
            ThemeMode theme,
            AppLanguage language,
            int pollIntervalSec
    ) {
        requirePrincipal(principal);
        var prefs = new UserPreferences();
        prefs.setUserId(principal.id());
        prefs.setTheme(theme != null ? theme : ThemeMode.DARK);
        prefs.setLanguage(language != null ? language : AppLanguage.EN);
        prefs.setPollIntervalSec(pollIntervalSec);

        UserPreferences saved = preferencesDao.save(prefs);
        eventBus.publish(new MetrixEvent.PollingIntervalChanged(saved.getPollIntervalSec()));
        return saved;
    }

    public void changeOwnPassword(
            Principal principal,
            String currentPassword,
            String newPassword,
            String confirmPassword
    ) throws AuthenticationException {
        requirePrincipal(principal);
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new AuthenticationException("Current password is incorrect.");
        }
        if (newPassword == null || !newPassword.equals(confirmPassword)) {
            throw new BadRequestException("New password and confirmation do not match");
        }
        Validators.requireStrongPassword(newPassword);
        authDao.changePassword(principal.id(), currentPassword, newPassword);
    }

    public List<AppUser> loadAllUsers(Principal principal) {
        requireAdmin(principal);
        return appUserDao.findAll();
    }

    public AppUser createUser(Principal principal, AppUser user, String rawPassword) {
        requireAdmin(principal);
        if (user == null) {
            throw new BadRequestException("User cannot be null");
        }
        user.setEmail(Validators.requireValidEmail(user.getEmail()));
        Validators.requireStrongPassword(rawPassword);

        String hash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(10));
        return appUserDao.create(user, hash);
    }

    public AppUser updateUser(Principal principal, AppUser user) {
        requireAdmin(principal);
        if (user == null || user.getId() == null) {
            throw new BadRequestException("User and user id cannot be null");
        }
        user.setEmail(Validators.requireValidEmail(user.getEmail()));

        if (principal.id().equals(user.getId())) {
            if (!user.isActive()) {
                throw new BadRequestException("Administrators cannot deactivate their own account");
            }
            if (user.getRole() != UserRole.ADMIN) {
                throw new BadRequestException("Administrators cannot revoke their own ADMIN role");
            }
        }
        return appUserDao.update(user);
    }

    public void resetUserPassword(Principal principal, Long targetUserId, String newRawPassword) {
        requireAdmin(principal);
        if (targetUserId == null) {
            throw new BadRequestException("Target user id cannot be null");
        }
        Validators.requireStrongPassword(newRawPassword);
        String newHash = BCrypt.hashpw(newRawPassword, BCrypt.gensalt(10));
        appUserDao.updatePasswordHash(targetUserId, newHash);
    }

    public void deleteUser(Principal principal, Long targetUserId) {
        requireAdmin(principal);
        if (targetUserId == null) {
            throw new BadRequestException("Target user id cannot be null");
        }
        if (principal.id().equals(targetUserId)) {
            throw new BadRequestException("Administrators cannot delete their own account");
        }
        appUserDao.delete(targetUserId);
    }

    public List<ServerAccessEntry> loadServerAccessForUser(Principal principal, Long targetUserId) {
        requireAdmin(principal);
        if (targetUserId == null) {
            throw new BadRequestException("Target user id cannot be null");
        }
        appUserDao.findById(targetUserId);

        List<Server> allServers = serverDao.findAll();
        var entries = new ArrayList<ServerAccessEntry>(allServers.size());
        for (Server server : allServers) {
            Map<Long, AccessLevel> accessMap = serverDao.findUserAccessByServerId(server.getId());
            entries.add(new ServerAccessEntry(server, accessMap.get(targetUserId)));
        }
        return entries;
    }

    public void saveServerAccessForUser(
            Principal principal,
            Long targetUserId,
            Map<Long, AccessLevel> accessByServerId
    ) {
        requireAdmin(principal);
        if (targetUserId == null || accessByServerId == null) {
            throw new BadRequestException("Target user id and access map cannot be null");
        }
        appUserDao.findById(targetUserId);

        for (Map.Entry<Long, AccessLevel> entry : accessByServerId.entrySet()) {
            Long serverId = entry.getKey();
            AccessLevel level = entry.getValue();
            if (level == null) {
                serverDao.revokeAccess(targetUserId, serverId);
            } else {
                serverDao.grantAccess(targetUserId, serverId, level);
            }
        }
    }

    private void requirePrincipal(Principal principal) {
        if (principal == null || principal.id() == null) {
            throw new BadRequestException("Authenticated principal is required");
        }
    }

    private void requireAdmin(Principal principal) {
        requirePrincipal(principal);
        if (!principal.isAdmin()) {
            throw new BadRequestException("Administrator privileges are required for this operation");
        }
    }
}