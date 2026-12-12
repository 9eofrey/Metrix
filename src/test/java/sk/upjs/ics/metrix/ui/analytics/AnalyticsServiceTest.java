package sk.upjs.ics.metrix.ui.analytics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetricScheduler;
import sk.upjs.ics.metrix.engine.MetricSimulator;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class AnalyticsServiceTest extends AbstractTimescaleContainerTest {

    private ServerDao serverDao;
    private MetricLogDao metricLogDao;
    private AppUserDao userDao;
    private MetricSimulator simulator;
    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        serverDao = Factory.INSTANCE.getServerDao();
        metricLogDao = Factory.INSTANCE.getMetricLogDao();
        userDao = Factory.INSTANCE.getAppUserDao();
        simulator = new MetricSimulator(new Random(42L));

        var scheduler = new MetricScheduler(
                serverDao,
                metricLogDao,
                Factory.INSTANCE.getAlertEngine(),
                simulator,
                new EventBus()
        );
        analyticsService = new AnalyticsService(serverDao, metricLogDao, scheduler);
    }

    @Test
    void loadAnalyticsAggregatesTimescaleBucketsAndOverallStats() {
        var srv = createServer("proxmox-01", "10.7.0.1");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MINUTES);

        metricLogDao.insertBatch(List.of(
                new MetricLog(now.minusSeconds(240), srv.getId(), 20.0, 40.0, 50.0, 45.0),
                new MetricLog(now.minusSeconds(180), srv.getId(), 40.0, 50.0, 50.2, 55.0),
                new MetricLog(now.minusSeconds(60), srv.getId(), 60.0, 60.0, 50.4, 65.0)
        ));

        AnalyticsSnapshot snapshot = analyticsService.loadAnalytics(srv.getId(), AnalyticsTimeRange.LAST_15M);

        assertThat(snapshot.serverId()).isEqualTo(srv.getId());
        assertThat(snapshot.timeRange()).isEqualTo(AnalyticsTimeRange.LAST_15M);
        assertThat(snapshot.buckets()).isNotEmpty();
        assertThat(snapshot.overallStats()).isPresent();

        var overall = snapshot.overallStats().get();
        assertThat(overall.avgCpu()).isCloseTo(40.0, within(0.01));
        assertThat(overall.maxCpu()).isCloseTo(60.0, within(0.01));
        assertThat(overall.avgRam()).isCloseTo(50.0, within(0.01));
        assertThat(overall.maxTemperature()).isCloseTo(65.0, within(0.01));
    }

    @Test
    void loadAccessibleServersRespectsUserAccessRules() {
        var s1 = createServer("srv-1", "10.7.1.1");
        var s2 = createServer("srv-2", "10.7.1.2");

        var admin = createUser("adm", "adm@metrix.local", UserRole.ADMIN);
        var viewer = createUser("view", "view@metrix.local", UserRole.VIEWER);
        serverDao.grantAccess(viewer.getId(), s1.getId(), AccessLevel.READ_ONLY);

        assertThat(analyticsService.loadAccessibleServers(toPrincipal(admin))).hasSize(2);
        assertThat(analyticsService.loadAccessibleServers(toPrincipal(viewer)))
                .extracting(Server::getId)
                .containsExactly(s1.getId());
    }

    @Test
    void triggerLoadSpikePermitsOperatorAndRejectsViewer() {
        var srv = createServer("edge-01", "10.7.2.1");
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var viewer = toPrincipal(createUser("vw", "vw@metrix.local", UserRole.VIEWER));

        assertThatThrownBy(() -> analyticsService.triggerLoadSpike(viewer, srv.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(simulator.isSpiking(srv.getId())).isFalse();

        analyticsService.triggerLoadSpike(operator, srv.getId());
        assertThat(simulator.isSpiking(srv.getId())).isTrue();
    }

    @Test
    void analyticsViewFxmlExistsOnClasspath() {
        assertThat(AnalyticsServiceTest.class.getResource("/fxml/AnalyticsView.fxml")).isNotNull();
    }

    private Server createServer(String name, String ip) {
        var server = new Server();
        server.setName(name);
        server.setIpAddress(ip);
        server.setCpuCores(8);
        server.setTotalRamGb(32);
        server.setTotalDiskGb(1000);
        server.setStatus(ServerStatus.ONLINE);
        server.setPollingEnabled(true);
        return serverDao.create(server);
    }

    private AppUser createUser(String username, String email, UserRole role) {
        var user = new AppUser();
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setActive(true);
        return userDao.create(user, BCrypt.hashpw("Pass123!Metrix", BCrypt.gensalt(4)));
    }

    private Principal toPrincipal(AppUser user) {
        return new Principal(user.getId(), user.getUsername(), user.getEmail(), user.getRole());
    }
}