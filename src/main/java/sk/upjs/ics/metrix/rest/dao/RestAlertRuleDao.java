package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;

import java.util.List;
import java.util.Objects;

public class RestAlertRuleDao implements AlertRuleDao {

    private final RestClient client;

    public RestAlertRuleDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<AlertRule> findAll() {
        return client.get("/api/alert-rules", new TypeReference<>() {});
    }

    @Override
    public List<AlertRule> findByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.get("/api/alert-rules?serverId=" + serverId, new TypeReference<>() {});
    }

    @Override
    public List<AlertRule> findActiveByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.get("/api/alert-rules?serverId=" + serverId + "&activeOnly=true", new TypeReference<>() {});
    }

    @Override
    public AlertRule findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        return client.get("/api/alert-rules/" + id, AlertRule.class);
    }

    @Override
    public AlertRule create(AlertRule rule) {
        if (rule == null) {
            throw new BadRequestException("Alert rule cannot be null");
        }
        return client.post("/api/alert-rules", rule, AlertRule.class);
    }

    @Override
    public AlertRule update(AlertRule rule) {
        if (rule == null || rule.getId() == null) {
            throw new BadRequestException("Alert rule and id cannot be null");
        }
        return client.put("/api/alert-rules/" + rule.getId(), rule, AlertRule.class);
    }

    @Override
    public void setActive(Long id, boolean active) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        client.patchVoid("/api/alert-rules/" + id + "/active", new RestPayloads.ActiveFlagPayload(active));
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Alert rule id cannot be null");
        }
        client.delete("/api/alert-rules/" + id);
    }
}
