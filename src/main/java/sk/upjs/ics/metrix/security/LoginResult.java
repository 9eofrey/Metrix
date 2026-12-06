package sk.upjs.ics.metrix.security;

import sk.upjs.ics.metrix.users.UserPreferences;

public record LoginResult(
        Principal principal,
        UserPreferences preferences
) {
}