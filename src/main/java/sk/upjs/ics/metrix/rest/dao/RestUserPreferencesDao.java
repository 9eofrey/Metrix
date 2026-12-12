package sk.upjs.ics.metrix.rest.dao;

import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;

import java.util.Objects;

public class RestUserPreferencesDao implements UserPreferencesDao {

    private final RestClient client;

    public RestUserPreferencesDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public UserPreferences findByUserId(Long userId) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        return client.get("/api/users/" + userId + "/preferences", UserPreferences.class);
    }

    @Override
    public UserPreferences save(UserPreferences preferences) {
        if (preferences == null || preferences.getUserId() == null) {
            throw new BadRequestException("Preferences and userId cannot be null");
        }
        return client.put("/api/users/" + preferences.getUserId() + "/preferences", preferences, UserPreferences.class);
    }
}
