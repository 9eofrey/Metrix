package sk.upjs.ics.metrix.rest.dao;

import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;
import sk.upjs.ics.metrix.security.AuthDao;
import sk.upjs.ics.metrix.security.Principal;

import java.util.Objects;

public class RestAuthDao implements AuthDao {

    private final RestClient client;

    public RestAuthDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public Principal authenticate(String usernameOrEmail, String rawPassword) throws AuthenticationException {
        return client.postAuth(
                "/api/auth/login",
                new RestPayloads.LoginPayload(usernameOrEmail, rawPassword),
                Principal.class
        );
    }

    @Override
    public void changePassword(Long userId, String currentRawPassword, String newRawPassword) throws AuthenticationException {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        client.postAuth(
                "/api/auth/change-password",
                new RestPayloads.ChangePasswordPayload(userId, currentRawPassword, newRawPassword),
                Void.class
        );
    }
}
