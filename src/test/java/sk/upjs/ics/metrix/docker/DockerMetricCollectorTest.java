package sk.upjs.ics.metrix.docker;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.alerts.AlertEngine;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetricScheduler;
import sk.upjs.ics.metrix.engine.MetrixEvent;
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

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class DockerMetricCollectorTest {

    @Test
    void collectsRealContainerMetricsAndSyncsContainersOnLinuxAndWindows() {
        var server = createServer(1L, "127.0.0.1", ServerStatus.OFFLINE, 4, 16, 100);
        var serverDao = new InMemoryServerDao(List.of(server));
        var containerDao = new InMemoryContainerDao();
        var eventBus = new EventBus();

        var existingCrashed = new ServiceContainer();
        existingCrashed.setId(10L);
        existingCrashed.setServerId(1L);
        existingCrashed.setName("worker-sync");
        existingCrashed.setImage("metrix/sync:1.4");
        existingCrashed.setStatus(ContainerStatus.RUNNING);
        containerDao.create(existingCrashed);

        DockerTransport fakeTransport = (endpoint, path, timeout) -> {
            if (path.startsWith("/containers/json")) {
                return new DockerHttpResponse(200, """
                        [
                          {
                            "Id": "aaaa1111",
                            "Names": ["/nginx-gateway"],
                            "Image": "nginx:1.27-alpine",
                            "State": "running",
                            "Status": "Up 3 hours",
                            "Ports": [{"PrivatePort": 80, "PublicPort": 8080, "Type": "tcp"}],
                            "SizeRootFs": 10737418240
                          },
                          {
                            "Id": "bbbb2222",
                            "Names": ["/worker-sync"],
                            "Image": "metrix/sync:1.4",
                            "State": "exited",
                            "Status": "Exited (137) 5 seconds ago",
                            "Ports": [],
                            "SizeRootFs": 5368709120
                          }
                        ]
                        """);
            }
            if (path.startsWith("/containers/aaaa1111/stats")) {
                return new DockerHttpResponse(200, """
                        {
                          "read": "2026-12-10T18:00:02.000000000Z",
                          "preread": "2026-12-10T18:00:00.000000000Z",
                          "cpu_stats": {
                            "cpu_usage": {"total_usage": 3000000000},
                            "system_cpu_usage": 20000000000,
                            "online_cpus": 4
                          },
                          "precpu_stats": {
                            "cpu_usage": {"total_usage": 2000000000},
                            "system_cpu_usage": 18000000000,
                            "online_cpus": 4
                          },
                          "memory_stats": {
                            "usage": 4294967296,
                            "stats": {"cache": 0}
                          }
                        }
                        """);
            }
            throw new IOException("Unexpected path: " + path);
        };

        var client = new DockerEngineClient(fakeTransport, Duration.ofSeconds(2));
        var collector = new DockerMetricCollector(
                client,
                serverDao,
                containerDao,
                eventBus,
                OperatingSystem.WINDOWS,
                "",
                Set.of("127.0.0.1"),
                2375,
                true,
                () -> 61.5
        );

        var statusEvents = new ArrayList<MetrixEvent.ServerUpdated>();
        eventBus.subscribe(MetrixEvent.ServerUpdated.class, statusEvents::add);

        Instant now = Instant.parse("2026-12-10T18:00:02Z");
        MetricLog log = collector.collect(server, now);

        // 1e9 / 2e9 = 50% CPU; 4 GiB / 16 GiB = 25% RAM; (10 + 5) GiB / 100 GiB = 15% Disk
        assertThat(log.serverId()).isEqualTo(1L);
        assertThat(log.cpuUsage()).isCloseTo(50.0, within(0.01));
        assertThat(log.ramUsage()).isCloseTo(25.0, within(0.01));
        assertThat(log.diskUsage()).isCloseTo(15.0, within(0.01));
        // Windows endpoint is local named pipe, thermal sensor returns 61.5°C
        assertThat(log.temperature()).isEqualTo(61.5);

        // Server transitioned from OFFLINE -> ONLINE
        assertThat(server.getStatus()).isEqualTo(ServerStatus.ONLINE);
        assertThat(statusEvents).hasSize(1);
        assertThat(statusEvents.get(0).status()).isEqualTo(ServerStatus.ONLINE);

        // Containers synced: nginx-gateway created as RUNNING, worker-sync updated to CRASHED
        List<ServiceContainer> synced = containerDao.findByServerId(1L);
        assertThat(synced).hasSize(2);
        assertThat(synced).anySatisfy(c -> {
            assertThat(c.getName()).isEqualTo("nginx-gateway");
            assertThat(c.getStatus()).isEqualTo(ContainerStatus.RUNNING);
            assertThat(c.getPort()).isEqualTo(8080);
        });
        assertThat(synced).anySatisfy(c -> {
            assertThat(c.getName()).isEqualTo("worker-sync");
            assertThat(c.getStatus()).isEqualTo(ContainerStatus.CRASHED);
        });
    }

    @Test
    void marksOfflineServerWithoutBreakingOtherServersInMetricScheduler() {
        var healthyServer = createServer(1L, "127.0.0.1", ServerStatus.ONLINE, 4, 16, 100);
        var offlineServer = createServer(2L, "192.168.10.99", ServerStatus.ONLINE, 4, 16, 100);

        var serverDao = new InMemoryServerDao(List.of(healthyServer, offlineServer));
        var containerDao = new InMemoryContainerDao();
        var metricLogDao = new InMemoryMetricLogDao();
        var eventBus = new EventBus();
        var alertEngine = new AlertEngine(new EmptyAlertRuleDao(), new EmptyIncidentDao(), serverDao, eventBus);

        DockerTransport transport = (endpoint, path, timeout) -> {
            if (endpoint.transportType() == DockerEndpoint.TransportType.TCP_HTTP) {
                throw new IOException("Connection refused to remote Docker daemon");
            }
            return new DockerHttpResponse(200, "[]");
        };

        var collector = new DockerMetricCollector(
                new DockerEngineClient(transport, Duration.ofSeconds(1)),
                serverDao,
                containerDao,
                eventBus,
                OperatingSystem.LINUX,
                "",
                Set.of("127.0.0.1"),
                2375,
                true,
                () -> null
        );

        var dbDisconnected = new AtomicBoolean(false);
        eventBus.subscribe(MetrixEvent.DatabaseStatusChanged.class, ev -> {
            if (!ev.connected()) {
                dbDisconnected.set(true);
            }
        });

        var scheduler = new MetricScheduler(serverDao, metricLogDao, alertEngine, collector, eventBus);
        List<MetricLog> batch = scheduler.collectOnce();

        assertThat(batch).hasSize(1);
        assertThat(batch.get(0).serverId()).isEqualTo(1L);
        assertThat(offlineServer.getStatus()).isEqualTo(ServerStatus.OFFLINE);
        assertThat(dbDisconnected.get()).isFalse();
        assertThatThrownBy(() -> collector.collect(offlineServer, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Server createServer(Long id, String ip, ServerStatus status, int cores, int ramGb, int diskGb) {
        var s = new Server();
        s.setId(id);
        s.setName("srv-" + id);
        s.setIpAddress(ip);
        s.setStatus(status);
        s.setPollingEnabled(true);
        s.setCpuCores(cores);
        s.setTotalRamGb(ramGb);
        s.setTotalDiskGb(diskGb);
        return s;
    }

    // --- Hand-written lightweight fakes matching project test style ---

    private static final class InMemoryServerDao implements ServerDao {
        private final Map<Long, Server> servers = new HashMap<>();

        InMemoryServerDao(List<Server> initial) {
            initial.forEach(s -> servers.put(s.getId(), s));
        }

        @Override public List<Server> findAll() { return new ArrayList<>(servers.values()); }
        @Override public Page<Server> findAll(PageRequest pr, String q, Long l, Long t) { throw new UnsupportedOperationException(); }
        @Override public List<Server> findAccessibleByUser(Long userId) { return findAll(); }
        @Override public List<Server> findAllPollingEnabled() {
            return servers.values().stream().filter(Server::isPollingEnabled).toList();
        }
        @Override public Server findById(Long id) { return servers.get(id); }
        @Override public Server create(Server server) { servers.put(server.getId(), server); return server; }
        @Override public Server update(Server server) { servers.put(server.getId(), server); return server; }
        @Override public void updateStatus(Long serverId, ServerStatus status) { servers.get(serverId).setStatus(status); }
        @Override public void updatePollingEnabled(Long serverId, boolean enabled) { servers.get(serverId).setPollingEnabled(enabled); }
        @Override public void grantAccess(Long u, Long s, AccessLevel l) {}
        @Override public void revokeAccess(Long u, Long s) {}
        @Override public Map<Long, AccessLevel> findUserAccessByServerId(Long serverId) { return Map.of(); }
        @Override public DashboardKpi getDashboardKpi() { return new DashboardKpi(0, 0, 0, 0, 0); }
        @Override public void delete(Long id) { servers.remove(id); }
    }

    private static final class InMemoryContainerDao implements ServiceContainerDao {
        private final Map<Long, ServiceContainer> containers = new HashMap<>();
        private long seq = 100L;

        @Override public List<ServiceContainer> findAll() { return new ArrayList<>(containers.values()); }
        @Override public List<ServiceContainer> findByServerId(Long serverId) {
            return containers.values().stream().filter(c -> serverId.equals(c.getServerId())).toList();
        }
        @Override public ServiceContainer findById(Long id) { return containers.get(id); }
        @Override public ServiceContainer create(ServiceContainer c) {
            if (c.getId() == null) c.setId(++seq);
            containers.put(c.getId(), c);
            return c;
        }
        @Override public ServiceContainer update(ServiceContainer c) { containers.put(c.getId(), c); return c; }
        @Override public void updateStatus(Long id, ContainerStatus status) { containers.get(id).setStatus(status); }
        @Override public void delete(Long id) { containers.remove(id); }
    }

    private static final class InMemoryMetricLogDao implements MetricLogDao {
        final List<MetricLog> inserted = new ArrayList<>();
        @Override public void insert(MetricLog log) { inserted.add(log); }
        @Override public void insertBatch(List<MetricLog> logs) { inserted.addAll(logs); }
        @Override public Optional<MetricLog> findLatestByServerId(Long serverId) { return Optional.empty(); }
        @Override public Map<Long, MetricLog> findLatestForAllServers() { return Map.of(); }
        @Override public List<MetricBucketStats> findBucketedStats(Long s, Instant f, Instant t, String b) { return List.of(); }
        @Override public Optional<MetricBucketStats> findOverallStats(Long s, Instant f, Instant t) { return Optional.empty(); }
    }

    private static final class EmptyAlertRuleDao implements AlertRuleDao {
        @Override public List<AlertRule> findAll() { return List.of(); }
        @Override public List<AlertRule> findByServerId(Long serverId) { return List.of(); }
        @Override public List<AlertRule> findActiveByServerId(Long serverId) { return List.of(); }
        @Override public AlertRule findById(Long id) { return null; }
        @Override public AlertRule create(AlertRule rule) { return rule; }
        @Override public AlertRule update(AlertRule rule) { return rule; }
        @Override public void setActive(Long id, boolean active) {}
        @Override public void delete(Long id) {}
    }

    private static final class EmptyIncidentDao implements IncidentDao {
        @Override public Page<Incident> findAll(PageRequest pr, IncidentStatus st, Long s) { return new Page<>(List.of(), 1, 10, 0); }
        @Override public List<Incident> findRecent(int limit) { return List.of(); }
        @Override public Optional<Incident> findLatestByRuleId(Long ruleId) { return Optional.empty(); }
        @Override public Incident findById(Long id) { return null; }
        @Override public Incident create(Incident incident) { return incident; }
        @Override public Incident acknowledge(Long incidentId, Long userId) { return null; }
        @Override public Incident resolve(Long incidentId, Long userId, String note) { return null; }
        @Override public void delete(Long id) {}
    }
}