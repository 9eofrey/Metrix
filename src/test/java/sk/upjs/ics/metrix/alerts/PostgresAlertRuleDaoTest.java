package sk.upjs.ics.metrix.alerts;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.UserRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresAlertRuleDaoTest extends AbstractTimescaleContainerTest {

    private AlertRuleDao ruleDao;
    private ServerDao serverDao;
    private AppUserDao userDao;

    @BeforeEach
    void setUp() {
        ruleDao = Factory.INSTANCE.getAlertRuleDao();
        serverDao = Factory.INSTANCE.getServerDao();
        userDao = Factory.INSTANCE.getAppUserDao();
    }

    @Test
    void createFindAllFindByServerAndActiveFilter() {
        var srv1 = createServer("proxmox-01", "10.2.0.1");
        var srv2 = createServer("nas-01", "10.2.0.2");
        var admin = createAdmin();

        var cpuRule = ruleDao.create(buildRule("High CPU", srv1.getId(), admin.getId(), MetricType.CPU, ComparisonOperator.GT, 85.0, Severity.HIGH, true));
        var ramDisabled = ruleDao.create(buildRule("RAM Watch", srv1.getId(), admin.getId(), MetricType.RAM, ComparisonOperator.GTE, 90.0, Severity.CRITICAL, false));
        ruleDao.create(buildRule("Disk Full", srv2.getId(), null, MetricType.DISK, ComparisonOperator.GTE, 92.0, Severity.MEDIUM, true));

        assertThat(cpuRule.getId()).isPositive();
        assertThat(cpuRule.getCreatedBy()).isEqualTo(admin.getId());
        assertThat(cpuRule.getCreatedAt()).isNotNull();

        assertThat(ruleDao.findAll()).hasSize(3);
        assertThat(ruleDao.findByServerId(srv1.getId()))
                .extracting(AlertRule::getName)
                .containsExactly("High CPU", "RAM Watch");


        assertThat(ruleDao.findActiveByServerId(srv1.getId()))
                .extracting(AlertRule::getId)
                .containsExactly(cpuRule.getId());

        assertThat(ruleDao.findById(ramDisabled.getId()).isActive()).isFalse();
    }

    @Test
    void updateSetActiveAndDelete() {
        var srv = createServer("edge-01", "10.2.0.10");
        var created = ruleDao.create(buildRule("Temp Warn", srv.getId(), null, MetricType.TEMP, ComparisonOperator.GT, 70.0, Severity.MEDIUM, true));

        created.setName("Temp Critical");
        created.setOperator(ComparisonOperator.GTE);
        created.setThreshold(82.5);
        created.setSeverity(Severity.CRITICAL);
        created.setDurationSeconds(15);
        created.setCooldownSeconds(300);

        var updated = ruleDao.update(created);
        assertThat(updated.getName()).isEqualTo("Temp Critical");
        assertThat(updated.getOperator()).isEqualTo(ComparisonOperator.GTE);
        assertThat(updated.getThreshold()).isEqualTo(82.5);
        assertThat(updated.getSeverity()).isEqualTo(Severity.CRITICAL);
        assertThat(updated.getDurationSeconds()).isEqualTo(15);
        assertThat(updated.getCooldownSeconds()).isEqualTo(300);

        ruleDao.setActive(updated.getId(), false);
        assertThat(ruleDao.findById(updated.getId()).isActive()).isFalse();

        assertThatThrownBy(() -> ruleDao.setActive(9999L, true))
                .isInstanceOf(NotFoundException.class);

        ruleDao.delete(updated.getId());
        assertThatThrownBy(() -> ruleDao.findById(updated.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectsInvalidFieldsAndMissingServer() {
        var srv = createServer("val-01", "10.2.0.20");

        var negativeDuration = buildRule("Bad Dur", srv.getId(), null, MetricType.CPU, ComparisonOperator.GT, 80.0, Severity.HIGH, true);
        negativeDuration.setDurationSeconds(-5);
        assertThatThrownBy(() -> ruleDao.create(negativeDuration))
                .isInstanceOf(BadRequestException.class);

        var noMetric = buildRule("No Metric", srv.getId(), null, null, ComparisonOperator.GT, 80.0, Severity.HIGH, true);
        assertThatThrownBy(() -> ruleDao.create(noMetric))
                .isInstanceOf(BadRequestException.class);

        var missingServer = buildRule("Ghost", 9999L, null, MetricType.CPU, ComparisonOperator.GT, 80.0, Severity.HIGH, true);
        assertThatThrownBy(() -> ruleDao.create(missingServer))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void deletingServerCascadesAlertRules() {
        var srv = createServer("cascade-01", "10.2.0.30");
        var rule = ruleDao.create(buildRule("CPU", srv.getId(), null, MetricType.CPU, ComparisonOperator.GT, 90.0, Severity.HIGH, true));

        serverDao.delete(srv.getId());

        assertThat(ruleDao.findByServerId(srv.getId())).isEmpty();
        assertThatThrownBy(() -> ruleDao.findById(rule.getId()))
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

    private AppUser createAdmin() {
        var user = new AppUser();
        user.setUsername("rule-admin");
        user.setEmail("rule-admin@metrix.local");
        user.setRole(UserRole.ADMIN);
        user.setActive(true);
        return userDao.create(user, BCrypt.hashpw("Admin123!", BCrypt.gensalt(4)));
    }

    private AlertRule buildRule(String name, Long serverId, Long createdBy, MetricType metric,
                                ComparisonOperator op, double threshold, Severity severity, boolean active) {
        var rule = new AlertRule();
        rule.setName(name);
        rule.setServerId(serverId);
        rule.setCreatedBy(createdBy);
        rule.setMetric(metric);
        rule.setOperator(op);
        rule.setThreshold(threshold);
        rule.setSeverity(severity);
        rule.setDurationSeconds(10);
        rule.setCooldownSeconds(60);
        rule.setActive(active);
        return rule;
    }
}