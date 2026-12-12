package sk.upjs.ics.metrix.rest;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.ComparisonOperator;
import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricBucketStats;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;
import sk.upjs.ics.metrix.rest.dao.RestAlertRuleDao;
import sk.upjs.ics.metrix.rest.dao.RestAppUserDao;
import sk.upjs.ics.metrix.rest.dao.RestAuthDao;
import sk.upjs.ics.metrix.rest.dao.RestIncidentDao;
import sk.upjs.ics.metrix.rest.dao.RestLocationDao;
import sk.upjs.ics.metrix.rest.dao.RestMetricLogDao;
import sk.upjs.ics.metrix.rest.dao.RestServerDao;
import sk.upjs.ics.metrix.rest.dao.RestServiceContainerDao;
import sk.upjs.ics.metrix.rest.dao.RestTagDao;
import sk.upjs.ics.metrix.rest.dao.RestUserPreferencesDao;
import sk.upjs.ics.metrix.rest.server.MetrixRestServer;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserRole;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RestDaoIntegrationTest extends AbstractTimescaleContainerTest {

    private static MetrixRestServer restServer;
    private static RestClient restClient;

    private static RestLocationDao locationDao;
    private static RestTagDao tagDao;
    private static RestServerDao serverDao;
    private static RestServiceContainerDao containerDao;
    private static RestAppUserDao userDao;
    private static RestUserPreferencesDao preferencesDao;
    private static RestAuthDao authDao;
    private static RestAlertRuleDao alertRuleDao;
    private static RestIncidentDao incidentDao;
    private static RestMetricLogDao metricLogDao;

    @BeforeAll
    static void startRestServer() {
        restServer = new MetrixRestServer(
                Factory.INSTANCE.getLocationDao(),
                Factory.INSTANCE.getTagDao(),
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getServiceContainerDao(),
                Factory.INSTANCE.getAppUserDao(),
                Factory.INSTANCE.getUserPreferencesDao(),
                Factory.INSTANCE.getAuthDao(),
                Factory.INSTANCE.getAlertRuleDao(),
                Factory.INSTANCE.getIncidentDao(),
                Factory.INSTANCE.getMetricLogDao()
        );
        int port = restServer.start(0);
        restClient = new RestClient("http://localhost:" + port);

        locationDao = new RestLocationDao(restClient);
        tagDao = new RestTagDao(restClient);
        serverDao = new RestServerDao(restClient);
        containerDao = new RestServiceContainerDao(restClient);
        userDao = new RestAppUserDao(restClient);
        preferencesDao = new RestUserPreferencesDao(restClient);
        authDao = new RestAuthDao(restClient);
        alertRuleDao = new RestAlertRuleDao(restClient);
        incidentDao = new RestIncidentDao(restClient);
        metricLogDao = new RestMetricLogDao(restClient);
    }

    @AfterAll
    static void stopRestServer() {
        if (restServer != null) {
            restServer.stop();
        }
    }

    @Test
    void healthEndpointReturnsUp() {
        var health = restClient.get("/api/health", RestPayloads.HealthResponse.class);
        assertThat(health.status()).isEqualTo("UP");
    }

    @Test
    void fullCrudAndErrorMappingAcrossInfrastructureAndAuthDaos() throws Exception {
        var loc = new Location();
        loc.setName("Rack-REST");
        loc.setRoomNumber("R-10");
        Location createdLoc = locationDao.create(loc);
        assertThat(createdLoc.getId()).isPositive();
        assertThat(locationDao.findAll()).extracting(Location::getName).containsExactly("Rack-REST");

        var dupLoc = new Location();
        dupLoc.setName("Rack-REST");
        assertThatThrownBy(() -> locationDao.create(dupLoc)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> locationDao.findById(99999L)).isInstanceOf(NotFoundException.class);

        var tag = new Tag();
        tag.setName("rest-prod");
        tag.setColorHex("#10B981");
        Tag createdTag = tagDao.create(tag);

        var operator = new AppUser();
        operator.setUsername("rest_op");
        operator.setEmail("rest_op@metrix.local");
        operator.setRole(UserRole.OPERATOR);
        operator.setActive(true);
        AppUser createdUser = userDao.create(operator, BCrypt.hashpw("Oper123!Rest", BCrypt.gensalt(4)));
        assertThat(userDao.findByUsername("rest_op")).isPresent();

        Principal principal = authDao.authenticate("rest_op", "Oper123!Rest");
        assertThat(principal.id()).isEqualTo(createdUser.getId());

        assertThatThrownBy(() -> authDao.authenticate("rest_op", "wrong-password"))
                .isInstanceOf(AuthenticationException.class);

        authDao.changePassword(createdUser.getId(), "Oper123!Rest", "NewPass123!Rest");
        assertThat(authDao.authenticate("rest_op", "NewPass123!Rest").username()).isEqualTo("rest_op");

        UserPreferences prefs = preferencesDao.findByUserId(createdUser.getId());
        prefs.setTheme(ThemeMode.LIGHT);
        prefs.setLanguage(AppLanguage.SK);
        prefs.setPollIntervalSec(5);
        UserPreferences savedPrefs = preferencesDao.save(prefs);
        assertThat(savedPrefs.getLanguage()).isEqualTo(AppLanguage.SK);
        assertThat(savedPrefs.getPollIntervalSec()).isEqualTo(5);

        var srv = new Server();
        srv.setName("rest-node-01");
        srv.setIpAddress("10.50.0.1");
        srv.setOs("Ubuntu 24.04");
        srv.setCpuCores(8);
        srv.setTotalRamGb(32);
        srv.setTotalDiskGb(1000);
        srv.setStatus(ServerStatus.ONLINE);
        srv.setPollingEnabled(true);
        srv.setLocation(createdLoc);
        srv.setTags(Set.of(createdTag));
        Server createdSrv = serverDao.create(srv);

        Page<Server> page = serverDao.findAll(PageRequest.of(1, 10), "rest-node", createdLoc.getId(), createdTag.getId());
        assertThat(page.totalCount()).isEqualTo(1);
        assertThat(page.content().get(0).getTags()).extracting(Tag::getName).containsExactly("rest-prod");

        serverDao.grantAccess(createdUser.getId(), createdSrv.getId(), AccessLevel.MANAGE);
        assertThat(serverDao.findAccessibleByUser(createdUser.getId())).hasSize(1);
        assertThat(serverDao.findUserAccessByServerId(createdSrv.getId()))
                .containsEntry(createdUser.getId(), AccessLevel.MANAGE);

        var container = new ServiceContainer();
        container.setServerId(createdSrv.getId());
        container.setName("rest-nginx");
        container.setImage("nginx:alpine");
        container.setPort(8080);
        container.setStatus(ContainerStatus.STOPPED);
        ServiceContainer createdCnt = containerDao.create(container);
        containerDao.updateStatus(createdCnt.getId(), ContainerStatus.RUNNING);
        assertThat(containerDao.findByServerId(createdSrv.getId()).get(0).getStatus())
                .isEqualTo(ContainerStatus.RUNNING);

        var rule = new AlertRule();
        rule.setName("REST High CPU");
        rule.setServerId(createdSrv.getId());
        rule.setCreatedBy(createdUser.getId());
        rule.setMetric(MetricType.CPU);
        rule.setOperator(ComparisonOperator.GT);
        rule.setThreshold(85.0);
        rule.setSeverity(Severity.CRITICAL);
        rule.setDurationSeconds(5);
        rule.setCooldownSeconds(60);
        AlertRule createdRule = alertRuleDao.create(rule);
        assertThat(alertRuleDao.findActiveByServerId(createdSrv.getId())).hasSize(1);

        var incident = new Incident();
        incident.setServerId(createdSrv.getId());
        incident.setRuleId(createdRule.getId());
        incident.setSeverity(Severity.CRITICAL);
        incident.setTriggeredValue(95.5);
        incident.setMessage("CPU spiked to 95.5%");
        Incident createdInc = incidentDao.create(incident);

        Incident acked = incidentDao.acknowledge(createdInc.getId(), createdUser.getId());
        assertThat(acked.getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);

        DashboardKpi kpi = serverDao.getDashboardKpi();
        assertThat(kpi.totalServers()).isEqualTo(1);
        assertThat(kpi.runningContainers()).isEqualTo(1);
        assertThat(kpi.openIncidents()).isEqualTo(1);

        Incident resolved = incidentDao.resolve(createdInc.getId(), createdUser.getId(), "Handled via REST");
        assertThat(resolved.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(incidentDao.findLatestByRuleId(createdRule.getId())).isPresent();

        Page<Incident> incPage = incidentDao.findAll(PageRequest.of(1, 5), IncidentStatus.RESOLVED, createdSrv.getId());
        assertThat(incPage.totalCount()).isEqualTo(1);

        Instant base = Instant.parse("2026-12-12T10:00:00Z");
        metricLogDao.insertBatch(List.of(
                new MetricLog(base, createdSrv.getId(), 40.0, 50.0, 30.0, 55.0),
                new MetricLog(base.plusSeconds(30), createdSrv.getId(), 80.0, 60.0, 31.0, 65.0)
        ));

        Map<Long, MetricLog> latestMap = metricLogDao.findLatestForAllServers();
        assertThat(latestMap.get(createdSrv.getId()).cpuUsage()).isEqualTo(80.0);

        List<MetricBucketStats> buckets = metricLogDao.findBucketedStats(
                createdSrv.getId(), base.minusSeconds(10), base.plusSeconds(60), "1 minute"
        );
        assertThat(buckets).hasSize(1);
        assertThat(buckets.get(0).avgCpu()).isEqualTo(60.0);
        assertThat(buckets.get(0).maxCpu()).isEqualTo(80.0);

        assertThat(metricLogDao.findOverallStats(createdSrv.getId(), base.minusSeconds(10), base.plusSeconds(60)))
                .isPresent();
    }
}
