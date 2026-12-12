package sk.upjs.ics.metrix.alerts;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class AlertEngine {

    public enum RuleState {
        INACTIVE,
        PENDING,
        FIRING
    }

    private static final Logger log = LoggerFactory.getLogger(AlertEngine.class);

    private final AlertRuleDao alertRuleDao;
    private final IncidentDao incidentDao;
    private final ServerDao serverDao;
    private final EventBus eventBus;

    private final Map<Long, Instant> pendingSince = new ConcurrentHashMap<>();
    private final Map<Long, RuleState> ruleStates = new ConcurrentHashMap<>();

    public AlertEngine(AlertRuleDao alertRuleDao, IncidentDao incidentDao, ServerDao serverDao, EventBus eventBus) {
        this.alertRuleDao = Objects.requireNonNull(alertRuleDao, "alertRuleDao cannot be null");
        this.incidentDao = Objects.requireNonNull(incidentDao, "incidentDao cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    public List<Incident> evaluate(Server server, MetricLog metricLog) {
        if (server == null || server.getId() == null || metricLog == null) {
            return List.of();
        }
        // Планове обслуговування або вимкнений моніторинг — алерти не генеруються
        if (server.getStatus() == ServerStatus.MAINTENANCE || !server.isPollingEnabled()) {
            return List.of();
        }

        List<AlertRule> activeRules = alertRuleDao.findActiveByServerId(server.getId());
        if (activeRules.isEmpty()) {
            return List.of();
        }

        Instant sampleTime = (metricLog.time() != null) ? metricLog.time() : Instant.now();
        var createdIncidents = new ArrayList<Incident>();
        boolean serverMarkedWarning = (server.getStatus() == ServerStatus.WARNING);

        for (AlertRule rule : activeRules) {
            Double actualValue = extractMetricValue(metricLog, rule.getMetric());
            if (actualValue == null) {
                resetRuleState(rule.getId());
                continue;
            }

            boolean breached = rule.getOperator().evaluate(actualValue, rule.getThreshold());
            if (!breached) {
                resetRuleState(rule.getId());
                continue;
            }

            Instant firstBreach = pendingSince.computeIfAbsent(rule.getId(), id -> sampleTime);
            long elapsedSeconds = Duration.between(firstBreach, sampleTime).getSeconds();

            if (elapsedSeconds < rule.getDurationSeconds()) {
                ruleStates.put(rule.getId(), RuleState.PENDING);
                log.atDebug()
                        .addKeyValue("ruleId", rule.getId())
                        .addKeyValue("serverId", server.getId())
                        .addKeyValue("elapsedSec", elapsedSeconds)
                        .addKeyValue("requiredSec", rule.getDurationSeconds())
                        .log("Alert rule is pending");
                continue;
            }

            ruleStates.put(rule.getId(), RuleState.FIRING);
            if (isSuppressedByExistingIncident(rule, sampleTime)) {
                continue;
            }

            Incident incident = buildIncident(server.getId(), rule, actualValue);
            Incident created = incidentDao.create(incident);
            createdIncidents.add(created);

            log.atWarn()
                    .addKeyValue("incidentId", created.getId())
                    .addKeyValue("ruleId", rule.getId())
                    .addKeyValue("serverId", server.getId())
                    .addKeyValue("severity", rule.getSeverity().name())
                    .log("Alert rule fired and created incident");

            eventBus.publish(new MetrixEvent.IncidentChanged(created, MetrixEvent.ChangeType.CREATED));

            if (!serverMarkedWarning) {
                serverDao.updateStatus(server.getId(), ServerStatus.WARNING);
                server.setStatus(ServerStatus.WARNING);
                serverMarkedWarning = true;
                eventBus.publish(new MetrixEvent.ServerUpdated(server.getId(), ServerStatus.WARNING));
            }
        }

        return createdIncidents;
    }

    public RuleState getRuleState(Long ruleId) {
        if (ruleId == null) {
            return RuleState.INACTIVE;
        }
        return ruleStates.getOrDefault(ruleId, RuleState.INACTIVE);
    }

    public void clearState() {
        pendingSince.clear();
        ruleStates.clear();
    }

    private boolean isSuppressedByExistingIncident(AlertRule rule, Instant sampleTime) {
        Optional<Incident> latestOpt = incidentDao.findLatestByRuleId(rule.getId());
        if (latestOpt.isEmpty()) {
            return false;
        }

        Incident latest = latestOpt.get();
        if (latest.getStatus() != IncidentStatus.RESOLVED) {
            return true;
        }

        if (rule.getCooldownSeconds() > 0 && latest.getCreatedAt() != null) {
            long secondsSinceLast = Duration.between(latest.getCreatedAt(), sampleTime).getSeconds();
            return secondsSinceLast < rule.getCooldownSeconds();
        }
        return false;
    }

    private Double extractMetricValue(MetricLog log, MetricType metric) {
        if (metric == null) {
            return null;
        }
        return switch (metric) {
            case CPU -> log.cpuUsage();
            case RAM -> log.ramUsage();
            case DISK -> log.diskUsage();
            case TEMP -> log.temperature();
        };
    }

    private Incident buildIncident(Long serverId, AlertRule rule, double actualValue) {
        String unit = (rule.getMetric() == MetricType.TEMP) ? "°C" : "%";
        String message = String.format(
                Locale.US,
                "[%s] %s %.1f%s %s %.1f%s",
                rule.getName(),
                rule.getMetric().name(),
                actualValue,
                unit,
                rule.getOperator().symbol(),
                rule.getThreshold(),
                unit
        );

        var incident = new Incident();
        incident.setServerId(serverId);
        incident.setRuleId(rule.getId());
        incident.setStatus(IncidentStatus.OPEN);
        incident.setSeverity(rule.getSeverity());
        incident.setTriggeredValue(actualValue);
        incident.setMessage(message);
        return incident;
    }

    private void resetRuleState(Long ruleId) {
        if (ruleId != null) {
            pendingSince.remove(ruleId);
            ruleStates.put(ruleId, RuleState.INACTIVE);
        }
    }
}