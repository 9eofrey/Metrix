package sk.upjs.ics.metrix.ui.alerts;

import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.engine.Validators;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class AlertsService {

    private static final int SCOPED_FETCH_LIMIT = 5000;

    private final AlertRuleDao alertRuleDao;
    private final IncidentDao incidentDao;
    private final ServerDao serverDao;
    private final EventBus eventBus;

    public AlertsService(
            AlertRuleDao alertRuleDao,
            IncidentDao incidentDao,
            ServerDao serverDao,
            EventBus eventBus
    ) {
        this.alertRuleDao = Objects.requireNonNull(alertRuleDao, "alertRuleDao cannot be null");
        this.incidentDao = Objects.requireNonNull(incidentDao, "incidentDao cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    public AlertsContext loadContext(Principal principal) {
        requirePrincipal(principal);

        List<Server> accessibleServers = serverDao.findAccessibleByUser(principal.id());
        Map<Long, String> namesById = new HashMap<>();
        for (Server server : accessibleServers) {
            namesById.put(server.getId(), server.getName());
        }

        Set<Long> manageableIds;
        if (principal.isAdmin()) {
            manageableIds = accessibleServers.stream().map(Server::getId).collect(Collectors.toSet());
        } else if (principal.canOperate()) {
            manageableIds = new HashSet<>();
            for (Server server : accessibleServers) {
                Map<Long, AccessLevel> access = serverDao.findUserAccessByServerId(server.getId());
                if (access.get(principal.id()) == AccessLevel.MANAGE) {
                    manageableIds.add(server.getId());
                }
            }
        } else {
            manageableIds = Set.of();
        }

        return new AlertsContext(accessibleServers, Set.copyOf(manageableIds), Map.copyOf(namesById));
    }

    public Page<Incident> loadIncidentsPage(
            Principal principal,
            PageRequest pageRequest,
            IncidentStatus statusFilter,
            Long serverId
    ) {
        requirePrincipal(principal);
        PageRequest effectivePage = (pageRequest == null) ? PageRequest.defaultPage() : pageRequest;

        if (principal.isAdmin()) {
            return incidentDao.findAll(effectivePage, statusFilter, serverId);
        }

        Set<Long> accessibleIds = serverDao.findAccessibleByUser(principal.id()).stream()
                .map(Server::getId)
                .collect(Collectors.toSet());

        if (accessibleIds.isEmpty()) {
            return new Page<>(List.of(), effectivePage.pageNumber(), effectivePage.pageSize(), 0L);
        }

        if (serverId != null) {
            if (!accessibleIds.contains(serverId)) {
                return new Page<>(List.of(), effectivePage.pageNumber(), effectivePage.pageSize(), 0L);
            }
            return incidentDao.findAll(effectivePage, statusFilter, serverId);
        }

        List<Incident> scoped = incidentDao.findAll(PageRequest.of(1, SCOPED_FETCH_LIMIT), statusFilter, null)
                .content().stream()
                .filter(inc -> accessibleIds.contains(inc.getServerId()))
                .toList();

        long total = scoped.size();
        int fromIdx = (int) Math.min(effectivePage.offset(), total);
        int toIdx = (int) Math.min((long) fromIdx + effectivePage.pageSize(), total);

        return new Page<>(scoped.subList(fromIdx, toIdx), effectivePage.pageNumber(), effectivePage.pageSize(), total);
    }

    public List<AlertRule> loadRules(Principal principal, Long serverId) {
        requirePrincipal(principal);

        if (principal.isAdmin()) {
            return (serverId != null) ? alertRuleDao.findByServerId(serverId) : alertRuleDao.findAll();
        }

        Set<Long> accessibleIds = serverDao.findAccessibleByUser(principal.id()).stream()
                .map(Server::getId)
                .collect(Collectors.toSet());

        if (serverId != null) {
            return accessibleIds.contains(serverId) ? alertRuleDao.findByServerId(serverId) : List.of();
        }

        return alertRuleDao.findAll().stream()
                .filter(rule -> accessibleIds.contains(rule.getServerId()))
                .toList();
    }

    public AlertRule createRule(Principal principal, AlertRule rule) {
        if (rule == null || rule.getServerId() == null) {
            throw new BadRequestException("Alert rule and serverId cannot be null");
        }
        requireCanManageServer(principal, rule.getServerId());
        Validators.requireValidThreshold(rule.getMetric(), rule.getThreshold());
        rule.setCreatedBy(principal.id());
        return alertRuleDao.create(rule);
    }

    public AlertRule updateRule(Principal principal, AlertRule rule) {
        if (rule == null || rule.getId() == null || rule.getServerId() == null) {
            throw new BadRequestException("Alert rule, id and serverId cannot be null");
        }
        AlertRule existing = alertRuleDao.findById(rule.getId());
        requireCanManageServer(principal, existing.getServerId());
        requireCanManageServer(principal, rule.getServerId());
        Validators.requireValidThreshold(rule.getMetric(), rule.getThreshold());
        return alertRuleDao.update(rule);
    }

    public AlertRule toggleRuleActive(Principal principal, AlertRule rule) {
        if (rule == null || rule.getId() == null) {
            throw new BadRequestException("Alert rule cannot be null");
        }
        AlertRule existing = alertRuleDao.findById(rule.getId());
        requireCanManageServer(principal, existing.getServerId());
        alertRuleDao.setActive(existing.getId(), !existing.isActive());
        return alertRuleDao.findById(existing.getId());
    }

    public void deleteRule(Principal principal, Long ruleId) {
        if (ruleId == null) {
            throw new BadRequestException("Rule id cannot be null");
        }
        AlertRule existing = alertRuleDao.findById(ruleId);
        requireCanManageServer(principal, existing.getServerId());
        alertRuleDao.delete(ruleId);
    }

    public Incident acknowledgeIncident(Principal principal, Long incidentId) {
        if (incidentId == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        Incident existing = incidentDao.findById(incidentId);
        requireCanManageServer(principal, existing.getServerId());

        Incident updated = incidentDao.acknowledge(incidentId, principal.id());
        eventBus.publish(new MetrixEvent.IncidentChanged(updated, MetrixEvent.ChangeType.ACKNOWLEDGED));
        return updated;
    }

    public Incident resolveIncident(Principal principal, Long incidentId, String resolutionNote) {
        if (incidentId == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        Incident existing = incidentDao.findById(incidentId);
        requireCanManageServer(principal, existing.getServerId());

        Incident resolved = incidentDao.resolve(incidentId, principal.id(), resolutionNote);
        eventBus.publish(new MetrixEvent.IncidentChanged(resolved, MetrixEvent.ChangeType.RESOLVED));

        maybeRecoverServerStatus(resolved.getServerId());
        return resolved;
    }

    public void deleteIncident(Principal principal, Long incidentId) {
        requireAdmin(principal);
        if (incidentId == null) {
            throw new BadRequestException("Incident id cannot be null");
        }
        Incident existing = incidentDao.findById(incidentId);
        incidentDao.delete(incidentId);
        eventBus.publish(new MetrixEvent.IncidentChanged(existing, MetrixEvent.ChangeType.DELETED));
        maybeRecoverServerStatus(existing.getServerId());
    }

    private void maybeRecoverServerStatus(Long serverId) {
        long openCount = incidentDao.findAll(PageRequest.of(1, 1), IncidentStatus.OPEN, serverId).totalCount();
        long ackCount = incidentDao.findAll(PageRequest.of(1, 1), IncidentStatus.ACKNOWLEDGED, serverId).totalCount();
        if (openCount == 0L && ackCount == 0L) {
            Server server = serverDao.findById(serverId);
            if (server.getStatus() == ServerStatus.WARNING) {
                serverDao.updateStatus(serverId, ServerStatus.ONLINE);
                eventBus.publish(new MetrixEvent.ServerUpdated(serverId, ServerStatus.ONLINE));
            }
        }
    }

    private void requirePrincipal(Principal principal) {
        if (principal == null || principal.id() == null) {
            throw new BadRequestException("Authenticated principal is required");
        }
    }

    private void requireAdmin(Principal principal) {
        requirePrincipal(principal);
        if (!principal.isAdmin()) {
            throw new BadRequestException("Administrator privileges are required for this operation");
        }
    }

    private void requireCanManageServer(Principal principal, Long serverId) {
        requirePrincipal(principal);
        if (principal.isAdmin()) {
            return;
        }
        if (!principal.canOperate()) {
            throw new BadRequestException("Read-only users cannot manage alerts or incidents");
        }
        Map<Long, AccessLevel> accessMap = serverDao.findUserAccessByServerId(serverId);
        if (accessMap.get(principal.id()) != AccessLevel.MANAGE) {
            throw new BadRequestException("Operator does not have MANAGE access on server " + serverId);
        }
    }
}