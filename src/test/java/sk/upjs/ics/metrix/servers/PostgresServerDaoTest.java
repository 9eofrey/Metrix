package sk.upjs.ics.metrix.servers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.locations.LocationDao;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresServerDaoTest extends AbstractTimescaleContainerTest {

    private ServerDao serverDao;
    private LocationDao locationDao;
    private TagDao tagDao;

    @BeforeEach
    void setUp() {
        serverDao = Factory.INSTANCE.getServerDao();
        locationDao = Factory.INSTANCE.getLocationDao();
        tagDao = Factory.INSTANCE.getTagDao();
    }

    @Test
    void createAndFindByIdLoadsLocationAndTags() {
        var rack = createLocation("Main Rack", "A-01");
        var prod = createTag("production", "#EF4444");
        var docker = createTag("docker-host", "#0EA5E9");

        var server = buildServer("proxmox-01", "192.168.10.10", ServerStatus.ONLINE, true, rack, Set.of(prod, docker));
        var created = serverDao.create(server);

        assertThat(created.getId()).isPositive();
        assertThat(created.getName()).isEqualTo("proxmox-01");
        assertThat(created.getIpAddress()).isEqualTo("192.168.10.10");
        assertThat(created.getLocation()).isNotNull();
        assertThat(created.getLocation().getName()).isEqualTo("Main Rack");
        assertThat(created.getTags()).extracting(Tag::getName)
                .containsExactlyInAnyOrder("production", "docker-host");
        assertThat(created.getCreatedAt()).isNotNull();
        assertThat(created.getUpdatedAt()).isNotNull();
    }

    @Test
    void createRejectsDuplicateIpAndInvalidFields() {
        serverDao.create(buildServer("node-1", "10.0.0.1", ServerStatus.ONLINE, true, null, Set.of()));

        var duplicateIp = buildServer("node-2", "10.0.0.1", ServerStatus.ONLINE, true, null, Set.of());
        assertThatThrownBy(() -> serverDao.create(duplicateIp))
                .isInstanceOf(ConflictException.class);

        var invalidCores = buildServer("node-3", "10.0.0.3", ServerStatus.ONLINE, true, null, Set.of());
        invalidCores.setCpuCores(0);
        assertThatThrownBy(() -> serverDao.create(invalidCores))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void findAllSupportsPaginationSearchLocationAndTagFilters() {
        var rack = createLocation("Main Rack", "A-01");
        var office = createLocation("Home Office", "B-02");
        var prod = createTag("production", "#EF4444");
        var db = createTag("database", "#8B5CF6");

        serverDao.create(buildServer("alpha-db", "192.168.1.10", ServerStatus.ONLINE, true, rack, Set.of(prod, db)));
        serverDao.create(buildServer("beta-web", "192.168.1.20", ServerStatus.WARNING, true, office, Set.of(prod)));
        serverDao.create(buildServer("gamma-nas", "10.0.0.30", ServerStatus.ONLINE, true, rack, Set.of()));

        // pagination 2 servers per page
        var page1 = serverDao.findAll(PageRequest.of(1, 2), null, null, null);
        assertThat(page1.totalCount()).isEqualTo(3);
        assertThat(page1.totalPages()).isEqualTo(2);
        assertThat(page1.content()).extracting(Server::getName)
                .containsExactly("alpha-db", "beta-web");

        var page2 = serverDao.findAll(PageRequest.of(2, 2), null, null, null);
        assertThat(page2.content()).extracting(Server::getName)
                .containsExactly("gamma-nas");

        // search by ip part
        var byIp = serverDao.findAll(PageRequest.defaultPage(), "192.168.1", null, null);
        assertThat(byIp.content()).extracting(Server::getName)
                .containsExactly("alpha-db", "beta-web");

        // location filter
        var byLocation = serverDao.findAll(PageRequest.defaultPage(), null, rack.getId(), null);
        assertThat(byLocation.content()).extracting(Server::getName)
                .containsExactly("alpha-db", "gamma-nas");

        // filter by one tag must return the whole server
        var byTag = serverDao.findAll(PageRequest.defaultPage(), null, null, db.getId());
        assertThat(byTag.content()).hasSize(1);
        assertThat(byTag.content().get(0).getName()).isEqualTo("alpha-db");
        assertThat(byTag.content().get(0).getTags()).extracting(Tag::getName)
                .containsExactlyInAnyOrder("production", "database");
    }

    @Test
    void updateReplacesFieldsLocationAndTags() {
        var rack = createLocation("Rack 1", "R1");
        var tagA = createTag("tag-a", "#111111");
        var tagB = createTag("tag-b", "#222222");

        var created = serverDao.create(buildServer("old-name", "10.0.1.1", ServerStatus.OFFLINE, false, rack, Set.of(tagA)));

        created.setName("new-name");
        created.setStatus(ServerStatus.ONLINE);
        created.setPollingEnabled(true);
        created.setLocation(null);
        created.setTags(Set.of(tagB));

        var updated = serverDao.update(created);
        assertThat(updated.getName()).isEqualTo("new-name");
        assertThat(updated.getStatus()).isEqualTo(ServerStatus.ONLINE);
        assertThat(updated.isPollingEnabled()).isTrue();
        assertThat(updated.getLocation()).isNull();
        assertThat(updated.getTags()).extracting(Tag::getName).containsExactly("tag-b");
    }

    @Test
    void updateStatusAndPollingEnabledAffectsPollingQuery() {
        var s1 = serverDao.create(buildServer("s1", "10.0.2.1", ServerStatus.ONLINE, true, null, Set.of()));
        var s2 = serverDao.create(buildServer("s2", "10.0.2.2", ServerStatus.ONLINE, true, null, Set.of()));
        var s3 = serverDao.create(buildServer("s3", "10.0.2.3", ServerStatus.ONLINE, false, null, Set.of()));


        serverDao.updateStatus(s2.getId(), ServerStatus.MAINTENANCE);
        serverDao.updatePollingEnabled(s3.getId(), false);

        assertThat(serverDao.findAllPollingEnabled())
                .extracting(Server::getId)
                .containsExactly(s1.getId());

        assertThatThrownBy(() -> serverDao.updateStatus(9999L, ServerStatus.ONLINE))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void userAccessGrantUpsertRevokeAndFindAccessibleByUser() {
        var s1 = serverDao.create(buildServer("srv-1", "10.0.3.1", ServerStatus.ONLINE, true, null, Set.of()));
        var s2 = serverDao.create(buildServer("srv-2", "10.0.3.2", ServerStatus.ONLINE, true, null, Set.of()));


        Long adminId = jdbc().queryForObject(
                "INSERT INTO app_users (username, email, password_hash, role) VALUES ('adm', 'adm@test', 'hash', 'ADMIN') RETURNING id",
                Long.class
        );
        Long operatorId = jdbc().queryForObject(
                "INSERT INTO app_users (username, email, password_hash, role) VALUES ('op', 'op@test', 'hash', 'OPERATOR') RETURNING id",
                Long.class
        );


        assertThat(serverDao.findAccessibleByUser(adminId)).hasSize(2);

        assertThat(serverDao.findAccessibleByUser(operatorId)).isEmpty();


        serverDao.grantAccess(operatorId, s1.getId(), AccessLevel.READ_ONLY);
        assertThat(serverDao.findUserAccessByServerId(s1.getId()))
                .containsEntry(operatorId, AccessLevel.READ_ONLY);

        serverDao.grantAccess(operatorId, s1.getId(), AccessLevel.MANAGE);
        assertThat(serverDao.findUserAccessByServerId(s1.getId()))
                .containsEntry(operatorId, AccessLevel.MANAGE);

        assertThat(serverDao.findAccessibleByUser(operatorId))
                .extracting(Server::getId)
                .containsExactly(s1.getId());

        serverDao.revokeAccess(operatorId, s1.getId());
        assertThat(serverDao.findAccessibleByUser(operatorId)).isEmpty();
    }

    @Test
    void getDashboardKpiCountsServersContainersAndOpenIncidents() {
        var s1 = serverDao.create(buildServer("kpi-1", "10.0.4.1", ServerStatus.ONLINE, true, null, Set.of()));
        var s2 = serverDao.create(buildServer("kpi-2", "10.0.4.2", ServerStatus.WARNING, true, null, Set.of()));
        serverDao.create(buildServer("kpi-3", "10.0.4.3", ServerStatus.OFFLINE, false, null, Set.of()));

        jdbc().update("INSERT INTO service_containers (server_id, name, status) VALUES (?, 'nginx', 'RUNNING')", s1.getId());
        jdbc().update("INSERT INTO service_containers (server_id, name, status) VALUES (?, 'redis', 'RUNNING')", s2.getId());
        jdbc().update("INSERT INTO service_containers (server_id, name, status) VALUES (?, 'worker', 'STOPPED')", s2.getId());

        jdbc().update("INSERT INTO incidents (server_id, status, severity, message) VALUES (?, 'OPEN', 'CRITICAL', 'High CPU')", s2.getId());
        jdbc().update("INSERT INTO incidents (server_id, status, severity, message) VALUES (?, 'ACKNOWLEDGED', 'HIGH', 'High RAM')", s2.getId());
        jdbc().update("INSERT INTO incidents (server_id, status, severity, message, resolved_at) VALUES (?, 'RESOLVED', 'LOW', 'Old', NOW())", s1.getId());

        var kpi = serverDao.getDashboardKpi();
        assertThat(kpi.totalServers()).isEqualTo(3);
        assertThat(kpi.onlineServers()).isEqualTo(1);
        assertThat(kpi.warningServers()).isEqualTo(1);
        assertThat(kpi.runningContainers()).isEqualTo(2);
        assertThat(kpi.openIncidents()).isEqualTo(2); // OPEN + ACKNOWLEDGED
    }

    @Test
    void deletingLocationSetsServerLocationToNullAndDeletingServerRemovesIt() {
        var loc = createLocation("Temp Room", "T1");
        var srv = serverDao.create(buildServer("temp-srv", "10.0.5.1", ServerStatus.ONLINE, true, loc, Set.of()));


        locationDao.delete(loc.getId());
        var reloaded = serverDao.findById(srv.getId());
        assertThat(reloaded.getLocation()).isNull();

        serverDao.delete(srv.getId());
        assertThatThrownBy(() -> serverDao.findById(srv.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    private Location createLocation(String name, String room) {
        var loc = new Location();
        loc.setName(name);
        loc.setRoomNumber(room);
        return locationDao.create(loc);
    }

    private Tag createTag(String name, String color) {
        var tag = new Tag();
        tag.setName(name);
        tag.setColorHex(color);
        return tagDao.create(tag);
    }

    private Server buildServer(String name, String ip, ServerStatus status, boolean polling, Location location, Set<Tag> tags) {
        var server = new Server();
        server.setName(name);
        server.setIpAddress(ip);
        server.setOs("Ubuntu 24.04 LTS");
        server.setCpuCores(8);
        server.setTotalRamGb(32);
        server.setTotalDiskGb(1000);
        server.setStatus(status);
        server.setPollingEnabled(polling);
        server.setLocation(location);
        server.setTags(tags);
        return server;
    }
}