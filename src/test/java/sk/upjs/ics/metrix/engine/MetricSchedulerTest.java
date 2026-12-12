package sk.upjs.ics.metrix.engine;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.alerts.AlertEngine;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.alerts.ComparisonOperator;
import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricBucketStats;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricSchedulerTest {

    private StubServerDao serverDao;
    private StubMetricLogDao metricDao;
    private StubAlertRuleDao ruleDao;
    private StubIncidentDao incidentDao;
    private EventBus eventBus;
    private MetricSimulator simulator;
    private AlertEngine alertEngine;
    private MetricScheduler scheduler;

    @BeforeEach
    void setUp() {
        serverDao = new StubServerDao();
        metricDao = new StubMetricLogDao();
        ruleDao = new StubAlertRuleDao();
        incidentDao = new StubIncidentDao();
        eventBus = new EventBus();
        simulator = new MetricSimulator(new Random(123L));
        alertEngine = new AlertEngine(ruleDao, incidentDao, serverDao, eventBus);
        scheduler = new MetricScheduler(serverDao, metricDao, alertEngine, simulator, eventBus);
    }

    @AfterEach
    void tearDown() {
        scheduler.stop();
    }

    @Test
    void collectOnceInsertsBatchPublishesEventsAndFiresAlertOnSpike() {
        var srv = buildServer(1L, "edge-01");
        serverDao.pollingServers.add(srv);

        var rule = new AlertRule();
        rule.setId(10L);
        rule.setServerId(1L);
        rule.setName("CPU Spike");
        rule.setMetric(MetricType.CPU);
        rule.setOperator(ComparisonOperator.GT);
        rule.setThreshold(90.0);
        rule.setSeverity(Severity.CRITICAL);
        rule.setDurationSeconds(0);
        rule.setCooldownSeconds(60);
        rule.setActive(true);
        ruleDao.rules.add(rule);

        var metricEvents = new ArrayList<MetrixEvent.MetricCollected>();
        var incidentEvents = new ArrayList<MetrixEvent.IncidentChanged>();
        eventBus.subscribe(MetrixEvent.MetricCollected.class, metricEvents::add);
        eventBus.subscribe(MetrixEvent.IncidentChanged.class, incidentEvents::add);

        // Запускаємо спайк -> CPU гарантовано >= 92% -> спрацьовує AlertEngine
        scheduler.triggerSpike(1L, 1);
        List<MetricLog> collected = scheduler.collectOnce();

        assertThat(collected).hasSize(1);
        assertThat(metricDao.insertedLogs).hasSize(1);
        assertThat(metricEvents).hasSize(1);
        assertThat(incidentEvents).hasSize(1);
        assertThat(incidentDao.createdIncidents).hasSize(1);
        assertThat(srv.getStatus()).isEqualTo(ServerStatus.WARNING);
    }

    @Test
    void handlesDatabaseDisconnectAndRecoveryWithoutCrashing() {
        serverDao.pollingServers.add(buildServer(1L, "db-01"));

        var dbEvents = new ArrayList<MetrixEvent.DatabaseStatusChanged>();
        eventBus.subscribe(MetrixEvent.DatabaseStatusChanged.class, dbEvents::add);

        // Імітуємо падіння БД на 2 тики поспіль -> подія disconnect має прийти лише 1 раз
        metricDao.failOnInsert = true;
        assertThat(scheduler.collectOnce()).isEmpty();
        assertThat(scheduler.collectOnce()).isEmpty();
        assertThat(dbEvents).hasSize(1);
        assertThat(dbEvents.get(0).connected()).isFalse();

        // БД відновилася -> приходить подія connected = true
        metricDao.failOnInsert = false;
        assertThat(scheduler.collectOnce()).hasSize(1);
        assertThat(dbEvents).hasSize(2);
        assertThat(dbEvents.get(1).connected()).isTrue();
    }

    @Test
    void validatesAllowedPollingIntervals() {
        assertThatThrownBy(() -> scheduler.start(3))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> scheduler.setIntervalSeconds(0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> scheduler.setIntervalSeconds(-5))
                .isInstanceOf(BadRequestException.class);

        scheduler.setIntervalSeconds(5);
        assertThat(scheduler.getIntervalSeconds()).isEqualTo(5);
    }

    @Test
    void startRunsBackgroundTickReactsToIntervalEventAndStopsCleanly() throws InterruptedException {
        serverDao.pollingServers.add(buildServer(1L, "live-node"));

        var latch = new CountDownLatch(1);
        eventBus.subscribe(MetrixEvent.MetricCollected.class, e -> latch.countDown());

        scheduler.start(1);
        assertThat(scheduler.isRunning()).isTrue();
        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();

        // Динамічна зміна інтервалу через EventBus (як із вікна Settings)
        eventBus.publish(new MetrixEvent.PollingIntervalChanged(5));
        assertThat(scheduler.getIntervalSeconds()).isEqualTo(5);

        scheduler.stop();
        assertThat(scheduler.isRunning()).isFalse();
        assertThat(eventBus.subscriberCount(MetrixEvent.PollingIntervalChanged.class)).isZero();
    }

    @Test
    void collectOnceReturnsEmptyListWhenNoServersEnabled() {
        assertThat(scheduler.collectOnce()).isEmpty();
        assertThat(metricDao.insertedLogs).isEmpty();
    }

    private Server buildServer(Long id, String name) {
        var server = new Server();
        server.setId(id);
        server.setName(name);
        server.setIpAddress("10.5.0." + id);
        server.setStatus(ServerStatus.ONLINE);
        server.setPollingEnabled(true);
        return server;
    }

    // --- Ізольовані стаб-DAO для швидких юніт-тестів ---

    private static class StubServerDao implements ServerDao {
        final List<Server> pollingServers = new CopyOnWriteArrayList<>();

        @Override public List<Server> findAllPollingEnabled() { return List.copyOf(pollingServers); }
        @Override public void updateStatus(Long serverId, ServerStatus status) { /* no-op */ }
        @Override public List<Server> findAll() { throw new UnsupportedOperationException(); }
        @Override public Page<Server> findAll(PageRequest p, String q, Long l, Long t) { throw new UnsupportedOperationException(); }
        @Override public List<Server> findAccessibleByUser(Long u) { throw new UnsupportedOperationException(); }
        @Override public Server findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public Server create(Server s) { throw new UnsupportedOperationException(); }
        @Override public Server update(Server s) { throw new UnsupportedOperationException(); }
        @Override public void updatePollingEnabled(Long id, boolean e) { throw new UnsupportedOperationException(); }
        @Override public void grantAccess(Long u, Long s, AccessLevel l) { throw new UnsupportedOperationException(); }
        @Override public void revokeAccess(Long u, Long s) { throw new UnsupportedOperationException(); }
        @Override public Map<Long, AccessLevel> findUserAccessByServerId(Long s) { throw new UnsupportedOperationException(); }
        @Override public DashboardKpi getDashboardKpi() { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }

    private static class StubMetricLogDao implements MetricLogDao {
        final List<MetricLog> insertedLogs = new CopyOnWriteArrayList<>();
        volatile boolean failOnInsert = false;

        @Override
        public void insertBatch(List<MetricLog> logs) {
            if (failOnInsert) {
                throw new RuntimeException("Simulated PostgreSQL connection refused");
            }
            insertedLogs.addAll(logs);
        }

        @Override public Map<Long, MetricLog> findLatestForAllServers() { return Map.of(); }
        @Override public void insert(MetricLog log) { throw new UnsupportedOperationException(); }
        @Override public Optional<MetricLog> findLatestByServerId(Long s) { throw new UnsupportedOperationException(); }
        @Override public List<MetricBucketStats> findBucketedStats(Long s, Instant f, Instant t, String b) { throw new UnsupportedOperationException(); }
        @Override public Optional<MetricBucketStats> findOverallStats(Long s, Instant f, Instant t) { throw new UnsupportedOperationException(); }
    }

    private static class StubAlertRuleDao implements AlertRuleDao {
        final List<AlertRule> rules = new CopyOnWriteArrayList<>();

        @Override public List<AlertRule> findActiveByServerId(Long serverId) {
            return rules.stream().filter(r -> r.getServerId().equals(serverId) && r.isActive()).toList();
        }
        @Override public List<AlertRule> findAll() { throw new UnsupportedOperationException(); }
        @Override public List<AlertRule> findByServerId(Long s) { throw new UnsupportedOperationException(); }
        @Override public AlertRule findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public AlertRule create(AlertRule r) { throw new UnsupportedOperationException(); }
        @Override public AlertRule update(AlertRule r) { throw new UnsupportedOperationException(); }
        @Override public void setActive(Long id, boolean a) { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }

    private static class StubIncidentDao implements IncidentDao {
        private final AtomicLong seq = new AtomicLong(1);
        final List<Incident> createdIncidents = new CopyOnWriteArrayList<>();

        @Override public Optional<Incident> findLatestByRuleId(Long ruleId) { return Optional.empty(); }
        @Override public Incident create(Incident incident) {
            incident.setId(seq.getAndIncrement());
            incident.setCreatedAt(Instant.now());
            createdIncidents.add(incident);
            return incident;
        }
        @Override public Page<Incident> findAll(PageRequest p, IncidentStatus s, Long srv) { throw new UnsupportedOperationException(); }
        @Override public List<Incident> findRecent(int l) { throw new UnsupportedOperationException(); }
        @Override public Incident findById(Long id) { throw new UnsupportedOperationException(); }
        @Override public Incident acknowledge(Long i, Long u) { throw new UnsupportedOperationException(); }
        @Override public Incident resolve(Long i, Long u, String n) { throw new UnsupportedOperationException(); }
        @Override public void delete(Long id) { throw new UnsupportedOperationException(); }
    }
}