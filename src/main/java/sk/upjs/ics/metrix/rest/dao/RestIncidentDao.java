package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class RestIncidentDao implements IncidentDao {

    private final RestClient client;

    public RestIncidentDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public Page<Incident> findAll(PageRequest pageRequest, IncidentStatus statusFilter, Long serverId) {
        PageRequest effective = (pageRequest == null) ? PageRequest.defaultPage() : pageRequest;
        var path = new StringBuilder("/api/incidents?page=")
                .append(effective.pageNumber())
                .append("&size=")
                .append(effective.pageSize());
        if (statusFilter != null) {
            path.append("&status=").append(statusFilter.name());
        }
        if (serverId != null) {
            path.append("&serverId=").append(serverId);
        }
        return client.get(path.toString(), new TypeReference<>() {});
    }

    @Override
    public List<Incident> findRecent(int limit) {
        if (limit < 1) {
            throw new BadRequestException("Limit must be at least 1");
        }
        return client.get("/api/incidents/recent?limit=" + limit, new TypeReference<>() {});
    }

    @Override
    public Optional<Incident> findLatestByRuleId(Long ruleId) {
        if (ruleId == null) {
            throw new BadRequestException("Rule id cannot be null");
        }
        return client.getOptional("/api/incidents/latest-by-rule/" + ruleId, Incident.class);
    }

    @Override
    public Incident findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        return client.get("/api/incidents/" + id, Incident.class);
    }

    @Override
    public Incident create(Incident incident) {
        if (incident == null) {
            throw new BadRequestException("Incident cannot be null");
        }
        return client.post("/api/incidents", incident, Incident.class);
    }

    @Override
    public Incident acknowledge(Long incidentId, Long userId) {
        if (incidentId == null || userId == null) {
            throw new BadRequestException("Incident id and user id cannot be null");
        }
        return client.post(
                "/api/incidents/" + incidentId + "/acknowledge",
                new RestPayloads.AcknowledgePayload(userId),
                Incident.class
        );
    }

    @Override
    public Incident resolve(Long incidentId, Long userId, String resolutionNote) {
        if (incidentId == null || userId == null) {
            throw new BadRequestException("Incident id and user id cannot be null");
        }
        return client.post(
                "/api/incidents/" + incidentId + "/resolve",
                new RestPayloads.ResolvePayload(userId, resolutionNote),
                Incident.class
        );
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        client.delete("/api/incidents/" + id);
    }
}
