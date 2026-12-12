package sk.upjs.ics.metrix.ui.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DashboardServiceTest extends AbstractTimescaleContainerTest {

    private ServerDao serverDao;
    private MetricLogDao metricLogDao;
    private IncidentDao incidentDao;
    private TagDao tagDao;
    private AppUserDao userDao;
    private DashboardService dashboardService;

    @BeforeEach
    void setUp() {
        serverDao = Factory.INSTANCE.getServerDao();
        metricLogDao = Factory.INSTANCE.getMetricLogDao();
        incidentDao = Factory.INSTANCE.getIncidentDao();
        tagDao = Factory.INSTANCE.getTagDao();
        userDao = Factory.INSTANCE.getAppUserDao();
        dashboardService = new DashboardService(serverDao, metricLogDao, incidentDao, tagDao);
    }

    @Test
    void loadSnapshotAppliesRowLevelAccessForServersAndRecentIncidents() {
        var prodTag = createTag("production", "#EF4444");
        var dbTag = createTag("database", "#8B5CF6");

        var srv1 = createServer("proxmox-01", "10.6.0.1", ServerStatus.ONLINE, Set.of(prodTag));
        var srv2 = createServer("db-01", "10.6.0.2", ServerStatus.WARNING, Set.of(dbTag));

        metricLogDao.insert(new MetricLog(Instant.parse("2026-12-06T10:00:00Z"), srv1.getId(), 35.0, 50.0, 40.0, 48.0));
        metricLogDao.insert(new MetricLog(Instant.parse("2026-12-06T10:00:00Z"), srv2.getId(), 88.0, 79.0, 62.0, 74.0));

        createIncident(srv1.getId(), Severity.MEDIUM, "Proxmox notice");
        createIncident(srv2.getId(), Severity.CRITICAL, "DB overload");

        var admin = createUser("admin", "admin@metrix.local", UserRole.ADMIN);
        var viewer = createUser("viewer", "viewer@metrix.local", UserRole.VIEWER);
        serverDao.grantAccess(viewer.getId(), srv1.getId(), AccessLevel.READ_ONLY);

        DashboardSnapshot adminSnap = dashboardService.loadSnapshot(toPrincipal(admin));
        assertThat(adminSnap.kpi().totalServers()).isEqualTo(2);
        assertThat(adminSnap.kpi().onlineServers()).isEqualTo(1);
        assertThat(adminSnap.kpi().warningServers()).isEqualTo(1);
        assertThat(adminSnap.kpi().openIncidents()).isEqualTo(2);
        assertThat(adminSnap.servers()).hasSize(2);
        assertThat(adminSnap.latestMetrics()).containsOnlyKeys(srv1.getId(), srv2.getId());
        assertThat(adminSnap.tags()).hasSize(2);
        assertThat(adminSnap.recentIncidents()).hasSize(2);

        DashboardSnapshot viewerSnap = dashboardService.loadSnapshot(toPrincipal(viewer));
        assertThat(viewerSnap.servers()).extracting(Server::getId).containsExactly(srv1.getId());
        assertThat(viewerSnap.recentIncidents()).extracting(Incident::getServerId).containsExactly(srv1.getId());
    }

    @Test
    void filterServersByTagHandlesNullAndSpecificTag() {
        var prod = createTag("production", "#EF4444");
        var storage = createTag("storage", "#10B981");

        var s1 = createServer("web-01", "10.6.1.1", ServerStatus.ONLINE, Set.of(prod));
        var s2 = createServer("nas-01", "10.6.1.2", ServerStatus.ONLINE, Set.of(storage));
        var s3 = createServer("bare-01", "10.6.1.3", ServerStatus.ONLINE, Set.of());

        List<Server> all = List.of(s1, s2, s3);

        assertThat(dashboardService.filterServersByTag(all, null)).hasSize(3);
        assertThat(dashboardService.filterServersByTag(all, prod.getId()))
                .extracting(Server::getName)
                .containsExactly("web-01");
        assertThat(dashboardService.filterServersByTag(all, storage.getId()))
                .extracting(Server::getName)
                .containsExactly("nas-01");
    }

    @Test
    void rejectsNullPrincipal() {
        assertThatThrownBy(() -> dashboardService.loadSnapshot(null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void dashboardViewFxmlExistsOnClasspath() {
        assertThat(DashboardServiceTest.class.getResource("/fxml/DashboardView.fxml")).isNotNull();
    }

    private Tag createTag(String name, String color) {
        var tag = new Tag();
        tag.setName(name);
        tag.setColorHex(color);
        return tagDao.create(tag);
    }

    private Server createServer(String name, String ip, ServerStatus status, Set<Tag> tags) {
        var server = new Server();
        server.setName(name);
        server.setIpAddress(ip);
        server.setCpuCores(4);
        server.setTotalRamGb(16);
        server.setTotalDiskGb(500);
        server.setStatus(status);
        server.setPollingEnabled(true);
        server.setTags(tags);
        return serverDao.create(server);
    }

    private void createIncident(Long serverId, Severity severity, String message) {
        var inc = new Incident();
        inc.setServerId(serverId);
        inc.setSeverity(severity);
        inc.setMessage(message);
        incidentDao.create(inc);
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