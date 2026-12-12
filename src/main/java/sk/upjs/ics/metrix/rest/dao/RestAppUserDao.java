package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class RestAppUserDao implements AppUserDao {

    private final RestClient client;

    public RestAppUserDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<AppUser> findAll() {
        return client.get("/api/users", new TypeReference<>() {});
    }

    @Override
    public AppUser findById(Long id) {
        if (id == null) {
            throw new BadRequestException("User id cannot be null");
        }
        return client.get("/api/users/" + id, AppUser.class);
    }

    @Override
    public Optional<AppUser> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return client.getOptional("/api/users/by-username?username=" + RestClient.encode(username.trim()), AppUser.class);
    }

    @Override
    public AppUser create(AppUser user, String passwordHash) {
        if (user == null) {
            throw new BadRequestException("User cannot be null");
        }
        return client.post("/api/users", new RestPayloads.CreateUserPayload(user, passwordHash), AppUser.class);
    }

    @Override
    public AppUser update(AppUser user) {
        if (user == null || user.getId() == null) {
            throw new BadRequestException("User and user id cannot be null");
        }
        return client.put("/api/users/" + user.getId(), user, AppUser.class);
    }

    @Override
    public void updatePasswordHash(Long userId, String newPasswordHash) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        client.patchVoid(
                "/api/users/" + userId + "/password-hash",
                new RestPayloads.PasswordHashPayload(newPasswordHash)
        );
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("User id cannot be null");
        }
        client.delete("/api/users/" + id);
    }
}
