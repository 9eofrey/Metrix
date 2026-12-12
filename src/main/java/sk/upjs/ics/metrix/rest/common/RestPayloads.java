package sk.upjs.ics.metrix.rest.common;

import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppUser;

public final class RestPayloads {

    private RestPayloads() {
    }

    public record ErrorResponse(int status, String message) {
    }

    public record HealthResponse(String status) {
    }

    public record LoginPayload(String usernameOrEmail, String rawPassword) {
    }

    public record ChangePasswordPayload(Long userId, String currentRawPassword, String newRawPassword) {
    }

    public record CreateUserPayload(AppUser user, String passwordHash) {
    }

    public record PasswordHashPayload(String passwordHash) {
    }

    public record ServerStatusPayload(ServerStatus status) {
    }

    public record PollingPayload(boolean enabled) {
    }

    public record AccessLevelPayload(AccessLevel level) {
    }

    public record ContainerStatusPayload(ContainerStatus status) {
    }

    public record ActiveFlagPayload(boolean active) {
    }

    public record AcknowledgePayload(Long userId) {
    }

    public record ResolvePayload(Long userId, String resolutionNote) {
    }
}
