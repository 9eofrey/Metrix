package sk.upjs.ics.metrix.incidents;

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
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresIncidentDaoTest extends AbstractTimescaleContainerTest {

    private IncidentDao incidentDao;
    private AlertRuleDao ruleDao;
    private ServerDao serverDao;
    private AppUserDao userDao;

    @BeforeEach
    void setUp() {
        incidentDao = Factory.INSTANCE.getIncidentDao();
        ruleDao = Factory.INSTANCE.getAlertRuleDao();
        serverDao = Factory.INSTANCE.getServerDao();
        userDao = Factory.INSTANCE.getAppUserDao();
    }

    @Test
    void createFindByIdAndFindRecentOrdersNewestFirst() {
        var srv = createServer("inc-srv-1", "10.3.0.1");

        var first = incidentDao.create(buildIncident(srv.getId(), null, Severity.MEDIUM, 81.2, "First warning"));
        var second = incidentDao.create(buildIncident(srv.getId(), null, Severity.HIGH, 88.5, "Second alert"));
        var third = incidentDao.create(buildIncident(srv.getId(), null, Severity.CRITICAL, 96.1, "Critical spike"));

        assertThat(first.getId()).isPositive();
        assertThat(first.getStatus()).isEqualTo(IncidentStatus.OPEN);
        assertThat(first.getCreatedAt()).isNotNull();
        assertThat(first.getResolvedAt()).isNull();

        var recent = incidentDao.findRecent(2);
        assertThat(recent).extracting(Incident::getId)
                .containsExactly(third.getId(), second.getId());

        assertThat(incidentDao.findById(first.getId()).getTriggeredValue()).isEqualTo(81.2);
    }

    @Test
    void findAllSupportsPaginationStatusAndServerFilters() {
        var srv1 = createServer("inc-srv-a", "10.3.0.10");
        var srv2 = createServer("inc-srv-b", "10.3.0.11");
        var op = createOperator();

        var i1 = incidentDao.create(buildIncident(srv1.getId(), null, Severity.HIGH, 85.0, "Srv1 Open 1"));
        var i2 = incidentDao.create(buildIncident(srv1.getId(), null, Severity.CRITICAL, 95.0, "Srv1 Resolved"));
        var i3 = incidentDao.create(buildIncident(srv2.getId(), null, Severity.LOW, 70.0, "Srv2 Open"));

        incidentDao.resolve(i2.getId(), op.getId(), "Restarted worker");

        var page1 = incidentDao.findAll(PageRequest.of(1, 2), null, null);
        assertThat(page1.totalCount()).isEqualTo(3);
        assertThat(page1.totalPages()).isEqualTo(2);
        assertThat(page1.content()).extracting(Incident::getId)
                .containsExactly(i3.getId(), i2.getId());

        var onlyOpen = incidentDao.findAll(PageRequest.defaultPage(), IncidentStatus.OPEN, null);
        assertThat(onlyOpen.content()).extracting(Incident::getId)
                .containsExactly(i3.getId(), i1.getId());

        var srv1Resolved = incidentDao.findAll(PageRequest.defaultPage(), IncidentStatus.RESOLVED, srv1.getId());
        assertThat(srv1Resolved.content()).extracting(Incident::getId)
                .containsExactly(i2.getId());
    }

    @Test
    void acknowledgeAndResolveLifecycleTransitions() {
        var srv = createServer("inc-life", "10.3.0.20");
        var op = createOperator();

        var created = incidentDao.create(buildIncident(srv.getId(), null, Severity.CRITICAL, 94.0, "CPU 94%"));

        // OPEN -> ACKNOWLEDGED
        var acked = incidentDao.acknowledge(created.getId(), op.getId());
        assertThat(acked.getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(acked.getAcknowledgedBy()).isEqualTo(op.getId());
        assertThat(acked.getAcknowledgedAt()).isNotNull();
        assertThat(acked.getResolvedAt()).isNull();

        // ACKNOWLEDGED -> RESOLVED
        var resolved = incidentDao.resolve(created.getId(), op.getId(), "Scaled container replicas");
        assertThat(resolved.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(resolved.getResolvedBy()).isEqualTo(op.getId());
        assertThat(resolved.getResolvedAt()).isNotNull();
        assertThat(resolved.getResolutionNote()).isEqualTo("Scaled container replicas");


        assertThatThrownBy(() -> incidentDao.acknowledge(created.getId(), op.getId()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> incidentDao.resolve(created.getId(), op.getId(), "Again"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void findLatestByRuleIdReturnsMostRecentIncident() {
        var srv = createServer("inc-rule-srv", "10.3.0.30");
        var rule = createRule(srv.getId(), "Edge CPU");

        assertThat(incidentDao.findLatestByRuleId(rule.getId())).isEmpty();

        incidentDao.create(buildIncident(srv.getId(), rule.getId(), Severity.HIGH, 86.0, "Spike 1"));
        var latest = incidentDao.create(buildIncident(srv.getId(), rule.getId(), Severity.HIGH, 92.0, "Spike 2"));

        assertThat(incidentDao.findLatestByRuleId(rule.getId()))
                .isPresent()
                .get()
                .extracting(Incident::getId)
                .isEqualTo(latest.getId());
    }

    @Test
    void deletingAlertRulePreservesIncidentHistoryWithNullRuleId() {
        var srv = createServer("inc-history", "10.3.0.40");
        var rule = createRule(srv.getId(), "Temporary Rule");
        var inc = incidentDao.create(buildIncident(srv.getId(), rule.getId(), Severity.HIGH, 89.0, "Rule triggered"));


        ruleDao.delete(rule.getId());

        var reloaded = incidentDao.findById(inc.getId());
        assertThat(reloaded.getRuleId()).isNull();
        assertThat(reloaded.getMessage()).isEqualTo("Rule triggered");
    }

    @Test
    void rejectsInvalidCreateAndDeleteWorks() {
        var srv = createServer("inc-val", "10.3.0.50");

        var blankMsg = buildIncident(srv.getId(), null, Severity.LOW, 10.0, "   ");
        assertThatThrownBy(() -> incidentDao.create(blankMsg))
                .isInstanceOf(BadRequestException.class);

        var resolvedWithoutTime = buildIncident(srv.getId(), null, Severity.LOW, 10.0, "Bad state");
        resolvedWithoutTime.setStatus(IncidentStatus.RESOLVED);
        assertThatThrownBy(() -> incidentDao.create(resolvedWithoutTime))
                .isInstanceOf(BadRequestException.class);

        var created = incidentDao.create(buildIncident(srv.getId(), null, Severity.LOW, 20.0, "To delete"));
        incidentDao.delete(created.getId());
        assertThatThrownBy(() -> incidentDao.findById(created.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    private Server createServer(String name, String ip) {
        var server = new Server();
        server.setName(name);
        server.setIpAddress(ip);
        server.setCpuCores(4);
        server.setTotalRamGb(16);
        server.setTotalDiskGb(500);
        server.setStatus(ServerStatus.ONLINE);
        server.setPollingEnabled(true);
        return serverDao.create(server);
    }

    private AlertRule createRule(Long serverId, String name) {
        var rule = new AlertRule();
        rule.setName(name);
        rule.setServerId(serverId);
        rule.setMetric(MetricType.CPU);
        rule.setOperator(ComparisonOperator.GT);
        rule.setThreshold(80.0);
        rule.setSeverity(Severity.HIGH);
        rule.setDurationSeconds(5);
        rule.setCooldownSeconds(60);
        rule.setActive(true);
        return ruleDao.create(rule);
    }

    private AppUser createOperator() {
        var user = new AppUser();
        user.setUsername("inc-op");
        user.setEmail("inc-op@metrix.local");
        user.setRole(UserRole.OPERATOR);
        user.setActive(true);
        return userDao.create(user, BCrypt.hashpw("Oper123!", BCrypt.gensalt(4)));
    }

    private Incident buildIncident(Long serverId, Long ruleId, Severity severity, Double value, String message) {
        var incident = new Incident();
        incident.setServerId(serverId);
        incident.setRuleId(ruleId);
        incident.setSeverity(severity);
        incident.setTriggeredValue(value);
        incident.setMessage(message);
        return incident;
    }
}