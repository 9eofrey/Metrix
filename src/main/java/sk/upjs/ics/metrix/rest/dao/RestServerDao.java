package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public class RestServerDao implements ServerDao {

    private final RestClient client;

    public RestServerDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<Server> findAll() {
        return client.get("/api/servers", new TypeReference<>() {});
    }

    @Override
    public Page<Server> findAll(PageRequest pageRequest, String searchQuery, Long locationId, Long tagId) {
        PageRequest effective = (pageRequest == null) ? PageRequest.defaultPage() : pageRequest;
        var path = new StringBuilder("/api/servers/page?page=")
                .append(effective.pageNumber())
                .append("&size=")
                .append(effective.pageSize());
        if (searchQuery != null && !searchQuery.isBlank()) {
            path.append("&q=").append(RestClient.encode(searchQuery.trim()));
        }
        if (locationId != null) {
            path.append("&locationId=").append(locationId);
        }
        if (tagId != null) {
            path.append("&tagId=").append(tagId);
        }
        return client.get(path.toString(), new TypeReference<>() {});
    }

    @Override
    public List<Server> findAccessibleByUser(Long userId) {
        if (userId == null) {
            throw new BadRequestException("User id cannot be null");
        }
        return client.get("/api/servers/accessible?userId=" + userId, new TypeReference<>() {});
    }

    @Override
    public List<Server> findAllPollingEnabled() {
        return client.get("/api/servers/polling-enabled", new TypeReference<>() {});
    }

    @Override
    public Server findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.get("/api/servers/" + id, Server.class);
    }

    @Override
    public Server create(Server server) {
        if (server == null) {
            throw new BadRequestException("Server cannot be null");
        }
        return client.post("/api/servers", server, Server.class);
    }

    @Override
    public Server update(Server server) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        return client.put("/api/servers/" + server.getId(), server, Server.class);
    }

    @Override
    public void updateStatus(Long serverId, ServerStatus status) {
        if (serverId == null || status == null) {
            throw new BadRequestException("Server id and status cannot be null");
        }
        client.patchVoid("/api/servers/" + serverId + "/status", new RestPayloads.ServerStatusPayload(status));
    }

    @Override
    public void updatePollingEnabled(Long serverId, boolean enabled) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        client.patchVoid("/api/servers/" + serverId + "/polling", new RestPayloads.PollingPayload(enabled));
    }

    @Override
    public void grantAccess(Long userId, Long serverId, AccessLevel level) {
        if (userId == null || serverId == null || level == null) {
            throw new BadRequestException("User id, server id and access level cannot be null");
        }
        client.putVoid(
                "/api/servers/" + serverId + "/access/" + userId,
                new RestPayloads.AccessLevelPayload(level)
        );
    }

    @Override
    public void revokeAccess(Long userId, Long serverId) {
        if (userId == null || serverId == null) {
            throw new BadRequestException("User id and server id cannot be null");
        }
        client.delete("/api/servers/" + serverId + "/access/" + userId);
    }

    @Override
    public Map<Long, AccessLevel> findUserAccessByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.get("/api/servers/" + serverId + "/access", new TypeReference<>() {});
    }

    @Override
    public DashboardKpi getDashboardKpi() {
        return client.get("/api/servers/kpi", DashboardKpi.class);
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        client.delete("/api/servers/" + id);
    }
}
