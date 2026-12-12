package sk.upjs.ics.metrix.security;

import sk.upjs.ics.metrix.exceptions.AuthenticationException;

public interface AuthDao {

    Principal authenticate(String usernameOrEmail, String rawPassword) throws AuthenticationException;

    void changePassword(Long userId, String currentRawPassword, String newRawPassword) throws AuthenticationException;
}