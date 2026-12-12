package sk.upjs.ics.metrix.users;

import java.util.List;
import java.util.Optional;

public interface AppUserDao {

    List<AppUser> findAll();

    AppUser findById(Long id);

    Optional<AppUser> findByUsername(String username);

    AppUser create(AppUser user, String passwordHash);

    AppUser update(AppUser user);

    void updatePasswordHash(Long userId, String newPasswordHash);

    void delete(Long id);
}