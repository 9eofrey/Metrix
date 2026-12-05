package sk.upjs.ics.metrix.alerts;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class AlertEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-05T12:00:00Z");

    private FakeAlertRuleDao ruleDao;
    private FakeIncidentDao incidentDao;
    private FakeServerDao serverDao;
    private EventBus eventBus;
    private AlertEngine engine;

    private List<MetrixEvent.IncidentChanged> incidentEvents;
    private List<MetrixEvent.ServerUpdated> serverEvents;

    @BeforeEach
    void setUp() {
        ruleDao = new FakeAlertRuleDao();
        incidentDao = new FakeIncidentDao();
        serverDao = new FakeServerDao();
        eventBus = new EventBus();
        engine = new AlertEngine(ruleDao, incidentDao, serverDao, eventBus);

        incidentEvents = new ArrayList<>();
        serverEvents = new ArrayList<>();
        eventBus.subscribe(MetrixEvent.IncidentChanged.class, incidentEvents::add);
        eventBus.subscribe(MetrixEvent.ServerUpdated.class, serverEvents::add);
    }

    @Test
    void firesImmediatelyWhenDurationIsZeroAndUpdatesServerToWarning() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        ruleDao.addRule(buildRule(10L, 1L, "High CPU", MetricType.CPU, ComparisonOperator.GT, 85.0, Severity.CRITICAL, 0, 60));

        var log = new MetricLog(T0, 1L, 92.5, 50.0, 40.0, 60.0);
        List<Incident> created = engine.evaluate(server, log);

        assertThat(created).hasSize(1);
        assertThat(created.get(0).getSeverity()).isEqualTo(Severity.CRITICAL);
        assertThat(created.get(0).getTriggeredValue()).isEqualTo(92.5);
        assertThat(created.get(0).getMessage()).contains("High CPU").contains("92.5% > 85.0%");
        assertThat(engine.getRuleState(10L)).isEqualTo(AlertEngine.RuleState.FIRING);

        assertThat(server.getStatus()).isEqualTo(ServerStatus.WARNING);
        assertThat(serverDao.statusUpdates).containsEntry(1L, ServerStatus.WARNING);
        assertThat(incidentEvents).hasSize(1);
        assertThat(incidentEvents.get(0).changeType()).isEqualTo(MetrixEvent.ChangeType.CREATED);
        assertThat(serverEvents).hasSize(1);
    }

    @Test
    void waitsForPendingDurationBeforeFiringAndResetsOnRecovery() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        ruleDao.addRule(buildRule(11L, 1L, "Sustained CPU", MetricType.CPU, ComparisonOperator.GTE, 80.0, Severity.HIGH, 10, 60));

        assertThat(engine.evaluate(server, new MetricLog(T0, 1L, 85.0, 40.0, 30.0, 55.0))).isEmpty();
        assertThat(engine.getRuleState(11L)).isEqualTo(AlertEngine.RuleState.PENDING);

        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(5), 1L, 60.0, 40.0, 30.0, 55.0))).isEmpty();
        assertThat(engine.getRuleState(11L)).isEqualTo(AlertEngine.RuleState.INACTIVE);

        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(10), 1L, 88.0, 40.0, 30.0, 55.0))).isEmpty();
        assertThat(engine.getRuleState(11L)).isEqualTo(AlertEngine.RuleState.PENDING);

        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(19), 1L, 89.0, 40.0, 30.0, 55.0))).isEmpty();
        assertThat(engine.getRuleState(11L)).isEqualTo(AlertEngine.RuleState.PENDING);

        List<Incident> created = engine.evaluate(server, new MetricLog(T0.plusSeconds(20), 1L, 91.0, 40.0, 30.0, 55.0));
        assertThat(created).hasSize(1);
        assertThat(engine.getRuleState(11L)).isEqualTo(AlertEngine.RuleState.FIRING);
    }

    @Test
    void suppressesDuplicateWhileOpenIncidentExists() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        ruleDao.addRule(buildRule(12L, 1L, "RAM High", MetricType.RAM, ComparisonOperator.GT, 90.0, Severity.HIGH, 0, 60));

        assertThat(engine.evaluate(server, new MetricLog(T0, 1L, 20.0, 95.0, 30.0, 50.0))).hasSize(1);
        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(5), 1L, 20.0, 96.0, 30.0, 50.0))).isEmpty();
        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(600), 1L, 20.0, 97.0, 30.0, 50.0))).isEmpty();

        assertThat(incidentDao.storage).hasSize(1);
    }

    @Test
    void respectsCooldownAfterIncidentIsResolved() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        ruleDao.addRule(buildRule(13L, 1L, "Temp Spike", MetricType.TEMP, ComparisonOperator.GT, 75.0, Severity.HIGH, 0, 120));

        incidentDao.nextCreatedAt = T0;
        var first = engine.evaluate(server, new MetricLog(T0, 1L, 30.0, 40.0, 30.0, 82.0));
        assertThat(first).hasSize(1);
        assertThat(first.get(0).getMessage()).contains("82.0°C > 75.0°C");

        incidentDao.resolve(first.get(0).getId(), 1L, "Cleaned fan");

        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(100), 1L, 30.0, 40.0, 30.0, 83.0))).isEmpty();

        incidentDao.nextCreatedAt = T0.plusSeconds(125);
        assertThat(engine.evaluate(server, new MetricLog(T0.plusSeconds(125), 1L, 30.0, 40.0, 30.0, 84.0))).hasSize(1);
    }

    @Test
    void skipsServersInMaintenanceOrWithPollingDisabled() {
        var maintenanceSrv = buildServer(1L, ServerStatus.MAINTENANCE, true);
        var disabledPollingSrv = buildServer(2L, ServerStatus.ONLINE, false);

        ruleDao.addRule(buildRule(14L, 1L, "CPU", MetricType.CPU, ComparisonOperator.GT, 10.0, Severity.CRITICAL, 0, 0));
        ruleDao.addRule(buildRule(15L, 2L, "CPU", MetricType.CPU, ComparisonOperator.GT, 10.0, Severity.CRITICAL, 0, 0));

        assertThat(engine.evaluate(maintenanceSrv, new MetricLog(T0, 1L, 99.0, 99.0, 99.0, 99.0))).isEmpty();
        assertThat(engine.evaluate(disabledPollingSrv, new MetricLog(T0, 2L, 99.0, 99.0, 99.0, 99.0))).isEmpty();
        assertThat(incidentDao.storage).isEmpty();
        assertThat(serverDao.statusUpdates).isEmpty();
    }

    @Test
    void ignoresInactiveRulesAndNullTemperature() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        var inactiveRule = buildRule(16L, 1L, "Inactive", MetricType.CPU, ComparisonOperator.GT, 10.0, Severity.LOW, 0, 0);
        inactiveRule.setActive(false);
        ruleDao.addRule(inactiveRule);

        ruleDao.addRule(buildRule(17L, 1L, "Temp Watch", MetricType.TEMP, ComparisonOperator.GT, 70.0, Severity.MEDIUM, 0, 0));

        var logWithNullTemp = new MetricLog(T0, 1L, 95.0, 40.0, 30.0, null);
        assertThat(engine.evaluate(server, logWithNullTemp)).isEmpty();
        assertThat(engine.getRuleState(17L)).isEqualTo(AlertEngine.RuleState.INACTIVE);
    }

    @Test
    void evaluatesLessThanAndDiskOperatorsCorrectly() {
        var server = buildServer(1L, ServerStatus.ONLINE, true);
        ruleDao.addRule(buildRule(18L, 1L, "Low Temp Freeze", MetricType.TEMP, ComparisonOperator.LT, 5.0, Severity.MEDIUM, 0, 0));
        ruleDao.addRule(buildRule(19L, 1L, "Disk Full", MetricType.DISK, ComparisonOperator.GTE, 90.0, Severity.HIGH, 0, 0));

        var created = engine.evaluate(server, new MetricLog(T0, 1L, 10.0, 20.0, 90.0, 2.5));
        assertThat(created).hasSize(2);
        assertThat(serverEvents).hasSize(1);
    }

    @Test
    void handlesNullArgumentsGracefully() {
        assertThat(engine.evaluate(null, new MetricLog(T0, 1L, 99.0, 99.0, 99.0, 99.0))).isEmpty();
        assertThat(engine.evaluate(buildServer(1L, ServerStatus.ONLINE, true), null)).isEmpty();
        assertThat(engine.getRuleState(null)).isEqualTo(AlertEngine.RuleState.INACTIVE);
    }

    private Server buildServer(Long id, ServerStatus status, boolean pollingEnabled) {
        var server = new Server();
        server.setId(id);
        server.setName("srv-" + id);
        server.setIpAddress("10.0.0." + id);
        server.setStatus(status);
        server.setPollingEnabled(pollingEnabled);
        return server;
    }

    private AlertRule buildRule(Long id, Long serverId, String name, MetricType metric,
                                ComparisonOperator op, double threshold, Severity severity,
                                int durationSec, int cooldownSec) {
        var rule = new AlertRule();
        rule.setId(id);
        rule.setServerId(serverId);
        rule.setName(name);
        rule.setMetric(metric);
        rule.setOperator(op);
        rule.setThreshold(threshold);
        rule.setSeverity(severity);
        rule.setDurationSeconds(durationSec);
        rule.setCooldownSeconds(cooldownSec);
        rule.setActive(true);
        return rule;
    }

    private static class FakeAlertRuleDao implements AlertRuleDao {
        private final List<AlertRule> rules = new ArrayList<>();

        void addRule(AlertRule rule) {
            rules.add(rule);
        }

        @Override public List<AlertRule> findAll() { return List.copyOf(rules); }
        @Override public List<AlertRule> findByServerId(Long serverId) {
            return rules.stream().filter(r -> r.getServerId().equals(serverId)).toList();
        }
        @Override public List<AlertRule> findActiveByServerId(Long serverId) {
            return rules.stream().filter(r -> r.getServerId().equals(serverId) && r.isActive()).toList();
        }
        @Override public AlertRule findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public AlertRule create(AlertRule rule) { throw new UnsupportedOperationException(); }
        @Override public AlertRule update(AlertRule rule) { throw new UnsupportedOperationException(); }
        @Override public void setActive(Long id, boolean active) { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }

    private static class FakeIncidentDao implements IncidentDao {
        private final AtomicLong seq = new AtomicLong(1);
        final List<Incident> storage = new ArrayList<>();
        Instant nextCreatedAt = T0;

        @Override
        public Optional<Incident> findLatestByRuleId(Long ruleId) {
            return storage.stream()
                    .filter(i -> ruleId.equals(i.getRuleId()))
                    .max(Comparator.comparing(Incident::getId));
        }

        @Override
        public Incident create(Incident incident) {
            incident.setId(seq.getAndIncrement());
            incident.setCreatedAt(nextCreatedAt);
            storage.add(incident);
            return incident;
        }

        @Override
        public Incident resolve(Long incidentId, Long userId, String resolutionNote) {
            Incident inc = storage.stream().filter(i -> i.getId().equals(incidentId)).findFirst().orElseThrow();
            inc.setStatus(IncidentStatus.RESOLVED);
            inc.setResolvedBy(userId);
            inc.setResolutionNote(resolutionNote);
            inc.setResolvedAt(nextCreatedAt);
            return inc;
        }

        @Override public Page<Incident> findAll(PageRequest p, IncidentStatus s, Long serverId) { throw new UnsupportedOperationException(); }
        @Override public List<Incident> findRecent(int limit) { throw new UnsupportedOperationException(); }
        @Override public Incident findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public Incident acknowledge(Long incidentId, Long userId) { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }

    private static class FakeServerDao implements ServerDao {
        final Map<Long, ServerStatus> statusUpdates = new HashMap<>();

        @Override
        public void updateStatus(Long serverId, ServerStatus status) {
            statusUpdates.put(serverId, status);
        }

        @Override public List<Server> findAll() { throw new UnsupportedOperationException(); }
        @Override public Page<Server> findAll(PageRequest p, String q, Long l, Long t) { throw new UnsupportedOperationException(); }
        @Override public List<Server> findAccessibleByUser(Long userId) { throw new UnsupportedOperationException(); }
        @Override public List<Server> findAllPollingEnabled() { throw new UnsupportedOperationException(); }
        @Override public Server findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public Server create(Server server) { throw new UnsupportedOperationException(); }
        @Override public Server update(Server server) { throw new UnsupportedOperationException(); }
        @Override public void updatePollingEnabled(Long serverId, boolean enabled) { throw new UnsupportedOperationException(); }
        @Override public void grantAccess(Long u, Long s, AccessLevel l) { throw new UnsupportedOperationException(); }
        @Override public void revokeAccess(Long u, Long s) { throw new UnsupportedOperationException(); }
        @Override public Map<Long, AccessLevel> findUserAccessByServerId(Long s) { throw new UnsupportedOperationException(); }
        @Override public DashboardKpi getDashboardKpi() { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }
}