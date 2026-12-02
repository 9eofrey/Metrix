package sk.upjs.ics.metrix.security;

import sk.upjs.ics.metrix.users.UserRole;

public record Principal(
        Long id,
        String username,
        String email,
        UserRole role
) {
    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }

    public boolean canOperate() {
        return role == UserRole.ADMIN || role == UserRole.OPERATOR;
    }
}