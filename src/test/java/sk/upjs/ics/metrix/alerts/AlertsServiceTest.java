package sk.upjs.ics.metrix.alerts;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.alerts.ComparisonOperator;
import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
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
import sk.upjs.ics.metrix.ui.alerts.AlertsContext;
import sk.upjs.ics.metrix.ui.alerts.AlertsService;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AlertsServiceTest extends AbstractTimescaleContainerTest {

    private AlertRuleDao ruleDao;
    private IncidentDao incidentDao;
    private ServerDao serverDao;
    private AppUserDao userDao;
    private EventBus eventBus;
    private AlertsService alertsService;

    @BeforeEach
    void setUp() {
        ruleDao = Factory.INSTANCE.getAlertRuleDao();
        incidentDao = Factory.INSTANCE.getIncidentDao();
        serverDao = Factory.INSTANCE.getServerDao();
        userDao = Factory.INSTANCE.getAppUserDao();
        eventBus = new EventBus();
        alertsService = new AlertsService(ruleDao, incidentDao, serverDao, eventBus);
    }

    @Test
    void alertRuleCrudValidatesThresholdAndEnforcesPermissions() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var viewer = toPrincipal(createUser("vw", "vw@metrix.local", UserRole.VIEWER));

        var managedSrv = createServer("edge-01", "10.9.0.1", ServerStatus.ONLINE);
        var roSrv = createServer("db-01", "10.9.0.2", ServerStatus.ONLINE);
        serverDao.grantAccess(operator.id(), managedSrv.getId(), AccessLevel.MANAGE);
        serverDao.grantAccess(operator.id(), roSrv.getId(), AccessLevel.READ_ONLY);

        var rule = buildRule("Edge CPU", managedSrv.getId(), MetricType.CPU, 85.0);
        AlertRule created = alertsService.createRule(operator, rule);
        assertThat(created.getId()).isPositive();
        assertThat(created.getCreatedBy()).isEqualTo(operator.id());

        AlertRule toggled = alertsService.toggleRuleActive(operator, created);
        assertThat(toggled.isActive()).isFalse();

        // Invalid threshold (> 100% for CPU) -> BadRequestException
        var badThreshold = buildRule("Invalid CPU", managedSrv.getId(), MetricType.CPU, 150.0);
        assertThatThrownBy(() -> alertsService.createRule(admin, badThreshold))
                .isInstanceOf(BadRequestException.class);

        // Operator can't create rules on READ_ONLY server, viewer - nowhere
        assertThatThrownBy(() -> alertsService.createRule(operator, buildRule("Forbidden", roSrv.getId(), MetricType.RAM, 80.0)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> alertsService.createRule(viewer, buildRule("Viewer", managedSrv.getId(), MetricType.RAM, 80.0)))
                .isInstanceOf(BadRequestException.class);

        alertsService.deleteRule(operator, created.getId());
        assertThat(alertsService.loadRules(admin, managedSrv.getId())).isEmpty();
    }

    @Test
    void incidentLifecycleAcknowledgeResolveAndAutoRecoversWarningServer() {
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var srv = createServer("warn-srv", "10.9.1.1", ServerStatus.WARNING);
        serverDao.grantAccess(operator.id(), srv.getId(), AccessLevel.MANAGE);

        var inc1 = createIncident(srv.getId(), Severity.CRITICAL, "CPU 96%");
        var inc2 = createIncident(srv.getId(), Severity.HIGH, "Temp 85C");

        var incEvents = new ArrayList<MetrixEvent.IncidentChanged>();
        var srvEvents = new ArrayList<MetrixEvent.ServerUpdated>();
        eventBus.subscribe(MetrixEvent.IncidentChanged.class, incEvents::add);
        eventBus.subscribe(MetrixEvent.ServerUpdated.class, srvEvents::add);


        Incident acked = alertsService.acknowledgeIncident(operator, inc1.getId());
        assertThat(acked.getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);

        Incident resolved1 = alertsService.resolveIncident(operator, inc1.getId(), "Killed runaway process");
        assertThat(resolved1.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(resolved1.getResolutionNote()).isEqualTo("Killed runaway process");
        assertThat(serverDao.findById(srv.getId()).getStatus()).isEqualTo(ServerStatus.WARNING);


        alertsService.resolveIncident(operator, inc2.getId(), "Cooling normalized");
        assertThat(serverDao.findById(srv.getId()).getStatus()).isEqualTo(ServerStatus.ONLINE);
        assertThat(srvEvents).hasSize(1);
        assertThat(srvEvents.get(0).status()).isEqualTo(ServerStatus.ONLINE);
        assertThat(incEvents).hasSize(3);
    }

    @Test
    void loadIncidentsPageSupportsPaginationStatusAndRoleScoping() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var viewer = toPrincipal(createUser("vw", "vw@metrix.local", UserRole.VIEWER));

        var s1 = createServer("srv-1", "10.9.2.1", ServerStatus.ONLINE);
        var s2 = createServer("srv-2", "10.9.2.2", ServerStatus.ONLINE);
        serverDao.grantAccess(viewer.id(), s1.getId(), AccessLevel.READ_ONLY);

        createIncident(s1.getId(), Severity.HIGH, "S1 #1");
        createIncident(s1.getId(), Severity.CRITICAL, "S1 #2");
        createIncident(s2.getId(), Severity.MEDIUM, "S2 #1");

        // Admin sees 3 incidents with pagination 2
        Page<Incident> adminPage1 = alertsService.loadIncidentsPage(admin, PageRequest.of(1, 2), IncidentStatus.OPEN, null);
        assertThat(adminPage1.totalCount()).isEqualTo(3);
        assertThat(adminPage1.totalPages()).isEqualTo(2);
        assertThat(adminPage1.content()).hasSize(2);

        // Viewer sees only 2 incidents his server s1
        Page<Incident> viewerPage = alertsService.loadIncidentsPage(viewer, PageRequest.of(1, 10), null, null);
        assertThat(viewerPage.totalCount()).isEqualTo(2);
        assertThat(viewerPage.content()).allMatch(i -> i.getServerId().equals(s1.getId()));
    }

    @Test
    void deleteIncidentRequiresAdminAndPublishesEvent() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var srv = createServer("del-srv", "10.9.3.1", ServerStatus.ONLINE);
        serverDao.grantAccess(operator.id(), srv.getId(), AccessLevel.MANAGE);

        var inc = createIncident(srv.getId(), Severity.LOW, "Minor event");

        assertThatThrownBy(() -> alertsService.deleteIncident(operator, inc.getId()))
                .isInstanceOf(BadRequestException.class);

        var events = new ArrayList<MetrixEvent.IncidentChanged>();
        eventBus.subscribe(MetrixEvent.IncidentChanged.class, events::add);

        alertsService.deleteIncident(admin, inc.getId());
        assertThat(events).hasSize(1);
        assertThat(events.get(0).changeType()).isEqualTo(MetrixEvent.ChangeType.DELETED);
    }

    @Test
    void loadContextComputesManageableServerIdsCorrectly() {
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var s1 = createServer("ctx-1", "10.9.4.1", ServerStatus.ONLINE);
        var s2 = createServer("ctx-2", "10.9.4.2", ServerStatus.ONLINE);
        serverDao.grantAccess(operator.id(), s1.getId(), AccessLevel.MANAGE);
        serverDao.grantAccess(operator.id(), s2.getId(), AccessLevel.READ_ONLY);

        AlertsContext ctx = alertsService.loadContext(operator);
        assertThat(ctx.servers()).hasSize(2);
        assertThat(ctx.manageableServerIds()).containsExactly(s1.getId());
        assertThat(ctx.serverNamesById()).containsEntry(s1.getId(), "ctx-1");
    }

    @Test
    void alertsViewFxmlExistsOnClasspath() {
        assertThat(AlertsServiceTest.class.getResource("/fxml/AlertsView.fxml")).isNotNull();
    }

    private Server createServer(String name, String ip, ServerStatus status) {
        var s = new Server();
        s.setName(name);
        s.setIpAddress(ip);
        s.setCpuCores(4);
        s.setTotalRamGb(16);
        s.setTotalDiskGb(500);
        s.setStatus(status);
        s.setPollingEnabled(true);
        return serverDao.create(s);
    }

    private AlertRule buildRule(String name, Long serverId, MetricType metric, double threshold) {
        var r = new AlertRule();
        r.setName(name);
        r.setServerId(serverId);
        r.setMetric(metric);
        r.setOperator(ComparisonOperator.GT);
        r.setThreshold(threshold);
        r.setSeverity(Severity.HIGH);
        r.setDurationSeconds(5);
        r.setCooldownSeconds(60);
        r.setActive(true);
        return r;
    }

    private Incident createIncident(Long serverId, Severity severity, String message) {
        var inc = new Incident();
        inc.setServerId(serverId);
        inc.setSeverity(severity);
        inc.setMessage(message);
        return incidentDao.create(inc);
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