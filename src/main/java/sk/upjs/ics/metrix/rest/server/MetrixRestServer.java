package sk.upjs.ics.metrix.rest.server;

import com.fasterxml.jackson.core.type.TypeReference;
import io.javalin.Javalin;
import io.javalin.http.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.locations.LocationDao;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.rest.common.JsonMapper;
import sk.upjs.ics.metrix.rest.common.RestPayloads;
import sk.upjs.ics.metrix.security.AuthDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserPreferencesDao;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MetrixRestServer {

    private static final Logger log = LoggerFactory.getLogger(MetrixRestServer.class);

    private final LocationDao locationDao;
    private final TagDao tagDao;
    private final ServerDao serverDao;
    private final ServiceContainerDao containerDao;
    private final AppUserDao appUserDao;
    private final UserPreferencesDao preferencesDao;
    private final AuthDao authDao;
    private final AlertRuleDao alertRuleDao;
    private final IncidentDao incidentDao;
    private final MetricLogDao metricLogDao;

    private Javalin app;

    public MetrixRestServer(
            LocationDao locationDao,
            TagDao tagDao,
            ServerDao serverDao,
            ServiceContainerDao containerDao,
            AppUserDao appUserDao,
            UserPreferencesDao preferencesDao,
            AuthDao authDao,
            AlertRuleDao alertRuleDao,
            IncidentDao incidentDao,
            MetricLogDao metricLogDao
    ) {
        this.locationDao = Objects.requireNonNull(locationDao, "locationDao cannot be null");
        this.tagDao = Objects.requireNonNull(tagDao, "tagDao cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.containerDao = Objects.requireNonNull(containerDao, "containerDao cannot be null");
        this.appUserDao = Objects.requireNonNull(appUserDao, "appUserDao cannot be null");
        this.preferencesDao = Objects.requireNonNull(preferencesDao, "preferencesDao cannot be null");
        this.authDao = Objects.requireNonNull(authDao, "authDao cannot be null");
        this.alertRuleDao = Objects.requireNonNull(alertRuleDao, "alertRuleDao cannot be null");
        this.incidentDao = Objects.requireNonNull(incidentDao, "incidentDao cannot be null");
        this.metricLogDao = Objects.requireNonNull(metricLogDao, "metricLogDao cannot be null");
    }

    public int start(int port) {
        if (app != null) {
            return app.port();
        }
        app = Javalin.create(config -> config.showJavalinBanner = false);
        registerExceptionHandlers(app);
        registerRoutes(app);
        app.start(port);
        log.atInfo().addKeyValue("port", app.port()).log("MetriX REST API server started");
        return app.port();
    }

    public int port() {
        return app != null ? app.port() : -1;
    }

    public void stop() {
        if (app != null) {
            log.info("Stopping MetriX REST API server");
            app.stop();
            app = null;
        }
    }

    private void registerExceptionHandlers(Javalin javalin) {
        javalin.exception(BadRequestException.class, (e, ctx) -> sendError(ctx, 400, e.getMessage()));
        javalin.exception(IllegalArgumentException.class, (e, ctx) -> sendError(ctx, 400, e.getMessage()));
        javalin.exception(AuthenticationException.class, (e, ctx) -> sendError(ctx, 401, e.getMessage()));
        javalin.exception(NotFoundException.class, (e, ctx) -> sendError(ctx, 404, e.getMessage()));
        javalin.exception(ConflictException.class, (e, ctx) -> sendError(ctx, 409, e.getMessage()));
        javalin.exception(Exception.class, (e, ctx) -> {
            log.atError().setCause(e).log("Unhandled exception in REST API");
            sendError(ctx, 500, e.getMessage() != null ? e.getMessage() : "Internal server error");
        });
    }

    private void registerRoutes(Javalin javalin) {
        javalin.get("/api/health", ctx -> sendJson(ctx, 200, new RestPayloads.HealthResponse("UP")));

        javalin.post("/api/auth/login", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.LoginPayload.class);
            Principal principal = authDao.authenticate(payload.usernameOrEmail(), payload.rawPassword());
            sendJson(ctx, 200, principal);
        });
        javalin.post("/api/auth/change-password", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.ChangePasswordPayload.class);
            authDao.changePassword(payload.userId(), payload.currentRawPassword(), payload.newRawPassword());
            ctx.status(204);
        });

        javalin.get("/api/locations", ctx -> sendJson(ctx, 200, locationDao.findAll()));
        javalin.get("/api/locations/{id}", ctx -> sendJson(ctx, 200, locationDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/locations", ctx -> {
            var loc = JsonMapper.fromJson(ctx.body(), Location.class);
            sendJson(ctx, 201, locationDao.create(loc));
        });
        javalin.put("/api/locations/{id}", ctx -> {
            var loc = JsonMapper.fromJson(ctx.body(), Location.class);
            loc.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, locationDao.update(loc));
        });
        javalin.delete("/api/locations/{id}", ctx -> {
            locationDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        javalin.get("/api/tags", ctx -> sendJson(ctx, 200, tagDao.findAll()));
        javalin.get("/api/tags/{id}", ctx -> sendJson(ctx, 200, tagDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/tags", ctx -> {
            var tag = JsonMapper.fromJson(ctx.body(), Tag.class);
            sendJson(ctx, 201, tagDao.create(tag));
        });
        javalin.put("/api/tags/{id}", ctx -> {
            var tag = JsonMapper.fromJson(ctx.body(), Tag.class);
            tag.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, tagDao.update(tag));
        });
        javalin.delete("/api/tags/{id}", ctx -> {
            tagDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        javalin.get("/api/users", ctx -> sendJson(ctx, 200, appUserDao.findAll()));
        javalin.get("/api/users/by-username", ctx -> {
            String username = ctx.queryParam("username");
            sendOptionalJson(ctx, appUserDao.findByUsername(username));
        });
        javalin.get("/api/users/{id}", ctx -> sendJson(ctx, 200, appUserDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/users", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.CreateUserPayload.class);
            sendJson(ctx, 201, appUserDao.create(payload.user(), payload.passwordHash()));
        });
        javalin.put("/api/users/{id}", ctx -> {
            var user = JsonMapper.fromJson(ctx.body(), AppUser.class);
            user.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, appUserDao.update(user));
        });
        javalin.patch("/api/users/{id}/password-hash", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.PasswordHashPayload.class);
            appUserDao.updatePasswordHash(pathLong(ctx, "id"), payload.passwordHash());
            ctx.status(204);
        });
        javalin.delete("/api/users/{id}", ctx -> {
            appUserDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });
        javalin.get("/api/users/{userId}/preferences", ctx ->
                sendJson(ctx, 200, preferencesDao.findByUserId(pathLong(ctx, "userId"))));
        javalin.put("/api/users/{userId}/preferences", ctx -> {
            var prefs = JsonMapper.fromJson(ctx.body(), UserPreferences.class);
            prefs.setUserId(pathLong(ctx, "userId"));
            sendJson(ctx, 200, preferencesDao.save(prefs));
        });

        javalin.get("/api/servers", ctx -> sendJson(ctx, 200, serverDao.findAll()));
        javalin.get("/api/servers/page", ctx -> {
            PageRequest pageReq = readPageRequest(ctx);
            String query = ctx.queryParam("q");
            Long locationId = queryLong(ctx, "locationId");
            Long tagId = queryLong(ctx, "tagId");
            sendJson(ctx, 200, serverDao.findAll(pageReq, query, locationId, tagId));
        });
        javalin.get("/api/servers/accessible", ctx ->
                sendJson(ctx, 200, serverDao.findAccessibleByUser(requiredQueryLong(ctx, "userId"))));
        javalin.get("/api/servers/polling-enabled", ctx -> sendJson(ctx, 200, serverDao.findAllPollingEnabled()));
        javalin.get("/api/servers/kpi", ctx -> sendJson(ctx, 200, serverDao.getDashboardKpi()));
        javalin.get("/api/servers/{id}", ctx -> sendJson(ctx, 200, serverDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/servers", ctx -> {
            var server = JsonMapper.fromJson(ctx.body(), Server.class);
            sendJson(ctx, 201, serverDao.create(server));
        });
        javalin.put("/api/servers/{id}", ctx -> {
            var server = JsonMapper.fromJson(ctx.body(), Server.class);
            server.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, serverDao.update(server));
        });
        javalin.patch("/api/servers/{id}/status", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.ServerStatusPayload.class);
            serverDao.updateStatus(pathLong(ctx, "id"), payload.status());
            ctx.status(204);
        });
        javalin.patch("/api/servers/{id}/polling", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.PollingPayload.class);
            serverDao.updatePollingEnabled(pathLong(ctx, "id"), payload.enabled());
            ctx.status(204);
        });
        javalin.get("/api/servers/{id}/access", ctx ->
                sendJson(ctx, 200, serverDao.findUserAccessByServerId(pathLong(ctx, "id"))));
        javalin.put("/api/servers/{id}/access/{userId}", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.AccessLevelPayload.class);
            serverDao.grantAccess(pathLong(ctx, "userId"), pathLong(ctx, "id"), payload.level());
            ctx.status(204);
        });
        javalin.delete("/api/servers/{id}/access/{userId}", ctx -> {
            serverDao.revokeAccess(pathLong(ctx, "userId"), pathLong(ctx, "id"));
            ctx.status(204);
        });
        javalin.delete("/api/servers/{id}", ctx -> {
            serverDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        javalin.get("/api/containers", ctx -> {
            Long serverId = queryLong(ctx, "serverId");
            sendJson(ctx, 200, serverId != null ? containerDao.findByServerId(serverId) : containerDao.findAll());
        });
        javalin.get("/api/containers/{id}", ctx -> sendJson(ctx, 200, containerDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/containers", ctx -> {
            var container = JsonMapper.fromJson(ctx.body(), ServiceContainer.class);
            sendJson(ctx, 201, containerDao.create(container));
        });
        javalin.put("/api/containers/{id}", ctx -> {
            var container = JsonMapper.fromJson(ctx.body(), ServiceContainer.class);
            container.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, containerDao.update(container));
        });
        javalin.patch("/api/containers/{id}/status", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.ContainerStatusPayload.class);
            containerDao.updateStatus(pathLong(ctx, "id"), payload.status());
            ctx.status(204);
        });
        javalin.delete("/api/containers/{id}", ctx -> {
            containerDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        javalin.get("/api/alert-rules", ctx -> {
            Long serverId = queryLong(ctx, "serverId");
            boolean activeOnly = Boolean.parseBoolean(ctx.queryParam("activeOnly"));
            if (serverId != null) {
                sendJson(ctx, 200, activeOnly
                        ? alertRuleDao.findActiveByServerId(serverId)
                        : alertRuleDao.findByServerId(serverId));
            } else {
                sendJson(ctx, 200, alertRuleDao.findAll());
            }
        });
        javalin.get("/api/alert-rules/{id}", ctx -> sendJson(ctx, 200, alertRuleDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/alert-rules", ctx -> {
            var rule = JsonMapper.fromJson(ctx.body(), AlertRule.class);
            sendJson(ctx, 201, alertRuleDao.create(rule));
        });
        javalin.put("/api/alert-rules/{id}", ctx -> {
            var rule = JsonMapper.fromJson(ctx.body(), AlertRule.class);
            rule.setId(pathLong(ctx, "id"));
            sendJson(ctx, 200, alertRuleDao.update(rule));
        });
        javalin.patch("/api/alert-rules/{id}/active", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.ActiveFlagPayload.class);
            alertRuleDao.setActive(pathLong(ctx, "id"), payload.active());
            ctx.status(204);
        });
        javalin.delete("/api/alert-rules/{id}", ctx -> {
            alertRuleDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        javalin.get("/api/incidents", ctx -> {
            PageRequest pageReq = readPageRequest(ctx);
            String rawStatus = ctx.queryParam("status");
            IncidentStatus statusFilter = (rawStatus != null && !rawStatus.isBlank())
                    ? IncidentStatus.valueOf(rawStatus.trim().toUpperCase())
                    : null;
            Long serverId = queryLong(ctx, "serverId");
            sendJson(ctx, 200, incidentDao.findAll(pageReq, statusFilter, serverId));
        });
        javalin.get("/api/incidents/recent", ctx -> {
            int limit = queryInt(ctx, "limit", 10);
            sendJson(ctx, 200, incidentDao.findRecent(limit));
        });
        javalin.get("/api/incidents/latest-by-rule/{ruleId}", ctx ->
                sendOptionalJson(ctx, incidentDao.findLatestByRuleId(pathLong(ctx, "ruleId"))));
        javalin.get("/api/incidents/{id}", ctx -> sendJson(ctx, 200, incidentDao.findById(pathLong(ctx, "id"))));
        javalin.post("/api/incidents", ctx -> {
            var incident = JsonMapper.fromJson(ctx.body(), Incident.class);
            sendJson(ctx, 201, incidentDao.create(incident));
        });
        javalin.post("/api/incidents/{id}/acknowledge", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.AcknowledgePayload.class);
            sendJson(ctx, 200, incidentDao.acknowledge(pathLong(ctx, "id"), payload.userId()));
        });
        javalin.post("/api/incidents/{id}/resolve", ctx -> {
            var payload = JsonMapper.fromJson(ctx.body(), RestPayloads.ResolvePayload.class);
            sendJson(ctx, 200, incidentDao.resolve(pathLong(ctx, "id"), payload.userId(), payload.resolutionNote()));
        });
        javalin.delete("/api/incidents/{id}", ctx -> {
            incidentDao.delete(pathLong(ctx, "id"));
            ctx.status(204);
        });

        // Metrics (TimescaleDB time-series)
        javalin.post("/api/metrics", ctx -> {
            var metric = JsonMapper.fromJson(ctx.body(), MetricLog.class);
            metricLogDao.insert(metric);
            ctx.status(204);
        });
        javalin.post("/api/metrics/batch", ctx -> {
            List<MetricLog> logs = JsonMapper.fromJson(ctx.body(), new TypeReference<>() {});
            metricLogDao.insertBatch(logs);
            ctx.status(204);
        });
        javalin.get("/api/metrics/latest", ctx -> sendJson(ctx, 200, metricLogDao.findLatestForAllServers()));
        javalin.get("/api/metrics/latest/{serverId}", ctx ->
                sendOptionalJson(ctx, metricLogDao.findLatestByServerId(pathLong(ctx, "serverId"))));
        javalin.get("/api/metrics/buckets", ctx -> {
            Long serverId = requiredQueryLong(ctx, "serverId");
            Instant from = requiredQueryInstant(ctx, "from");
            Instant to = requiredQueryInstant(ctx, "to");
            String interval = ctx.queryParam("interval");
            sendJson(ctx, 200, metricLogDao.findBucketedStats(serverId, from, to, interval));
        });
        javalin.get("/api/metrics/overall", ctx -> {
            Long serverId = requiredQueryLong(ctx, "serverId");
            Instant from = requiredQueryInstant(ctx, "from");
            Instant to = requiredQueryInstant(ctx, "to");
            sendOptionalJson(ctx, metricLogDao.findOverallStats(serverId, from, to));
        });
    }

    private void sendJson(Context ctx, int status, Object payload) {
        ctx.status(status)
                .contentType("application/json; charset=utf-8")
                .result(JsonMapper.toJson(payload));
    }

    private void sendOptionalJson(Context ctx, Optional<?> payload) {
        if (payload.isEmpty()) {
            ctx.status(204);
        } else {
            sendJson(ctx, 200, payload.get());
        }
    }

    private void sendError(Context ctx, int status, String message) {
        sendJson(ctx, status, new RestPayloads.ErrorResponse(status, message != null ? message : "Error"));
    }

    private PageRequest readPageRequest(Context ctx) {
        int page = queryInt(ctx, "page", PageRequest.DEFAULT_PAGE_NUMBER);
        int size = queryInt(ctx, "size", PageRequest.DEFAULT_PAGE_SIZE);
        return PageRequest.of(page, size);
    }

    private Long pathLong(Context ctx, String name) {
        try {
            return Long.parseLong(ctx.pathParam(name));
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid path parameter '" + name + "'");
        }
    }

    private Long queryLong(Context ctx, String name) {
        String raw = ctx.queryParam(name);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid query parameter '" + name + "'");
        }
    }

    private Long requiredQueryLong(Context ctx, String name) {
        Long value = queryLong(ctx, name);
        if (value == null) {
            throw new BadRequestException("Missing required query parameter '" + name + "'");
        }
        return value;
    }

    private int queryInt(Context ctx, String name, int defaultValue) {
        String raw = ctx.queryParam(name);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid integer parameter '" + name + "'");
        }
    }

    private Instant requiredQueryInstant(Context ctx, String name) {
        String raw = ctx.queryParam(name);
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Missing required timestamp parameter '" + name + "'");
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Invalid ISO-8601 timestamp '" + name + "': " + raw);
        }
    }
}
