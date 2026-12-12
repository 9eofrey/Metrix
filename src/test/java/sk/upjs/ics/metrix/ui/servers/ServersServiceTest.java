package sk.upjs.ics.metrix.ui.servers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.locations.LocationDao;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServersServiceTest extends AbstractTimescaleContainerTest {

    private ServerDao serverDao;
    private ServiceContainerDao containerDao;
    private LocationDao locationDao;
    private TagDao tagDao;
    private AppUserDao userDao;
    private EventBus eventBus;
    private ServersService serversService;

    @BeforeEach
    void setUp() {
        serverDao = Factory.INSTANCE.getServerDao();
        containerDao = Factory.INSTANCE.getServiceContainerDao();
        locationDao = Factory.INSTANCE.getLocationDao();
        tagDao = Factory.INSTANCE.getTagDao();
        userDao = Factory.INSTANCE.getAppUserDao();
        eventBus = new EventBus();
        serversService = new ServersService(serverDao, containerDao, locationDao, tagDao, eventBus);
    }

    @Test
    void loadSnapshotComputesAccessibleAndManageableServersByRole() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var viewer = toPrincipal(createUser("vw", "vw@metrix.local", UserRole.VIEWER));

        var s1 = serversService.createServer(admin, buildServer("srv-1", "10.8.0.1", null, Set.of()));
        var s2 = serversService.createServer(admin, buildServer("srv-2", "10.8.0.2", null, Set.of()));
        serversService.createServer(admin, buildServer("srv-3", "10.8.0.3", null, Set.of()));

        serverDao.grantAccess(operator.id(), s1.getId(), AccessLevel.MANAGE);
        serverDao.grantAccess(operator.id(), s2.getId(), AccessLevel.READ_ONLY);
        serverDao.grantAccess(viewer.id(), s1.getId(), AccessLevel.READ_ONLY);

        ServersSnapshot opSnap = serversService.loadSnapshot(operator);
        assertThat(opSnap.servers()).extracting(Server::getId).containsExactlyInAnyOrder(s1.getId(), s2.getId());
        assertThat(opSnap.manageableServerIds()).containsExactly(s1.getId());

        ServersSnapshot vwSnap = serversService.loadSnapshot(viewer);
        assertThat(vwSnap.servers()).extracting(Server::getId).containsExactly(s1.getId());
        assertThat(vwSnap.manageableServerIds()).isEmpty();
    }

    @Test
    void toggleMaintenanceModeUpdatesStatusPollingAndPublishesEvent() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var srv = serversService.createServer(admin, buildServer("edge-01", "10.8.1.1", null, Set.of()));
        var events = new ArrayList<MetrixEvent.ServerUpdated>();
        eventBus.subscribe(MetrixEvent.ServerUpdated.class, events::add);
        Server inMaintenance = serversService.toggleMaintenanceMode(admin, srv);
        assertThat(inMaintenance.getStatus()).isEqualTo(ServerStatus.MAINTENANCE);
        assertThat(inMaintenance.isPollingEnabled()).isFalse();
        Server restored = serversService.toggleMaintenanceMode(admin, inMaintenance);
        assertThat(restored.getStatus()).isEqualTo(ServerStatus.ONLINE);
        assertThat(restored.isPollingEnabled()).isTrue();
        assertThat(events).hasSize(2);
    }

    @Test
    void containerCrudAndStartStopRespectPermissionsAndConstraints() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));
        var viewer = toPrincipal(createUser("vw", "vw@metrix.local", UserRole.VIEWER));
        var managedSrv = serversService.createServer(admin, buildServer("srv-managed", "10.8.2.1", null, Set.of()));
        var readOnlySrv = serversService.createServer(admin, buildServer("srv-ro", "10.8.2.2", null, Set.of()));
        serverDao.grantAccess(operator.id(), managedSrv.getId(), AccessLevel.MANAGE);
        serverDao.grantAccess(operator.id(), readOnlySrv.getId(), AccessLevel.READ_ONLY);
        var c = new ServiceContainer();
        c.setServerId(managedSrv.getId());
        c.setName("nginx");
        c.setImage("nginx:1.27");
        c.setPort(80);
        c.setStatus(ContainerStatus.STOPPED);

        ServiceContainer created = serversService.createContainer(operator, c);
        assertThat(created.getStatus()).isEqualTo(ContainerStatus.STOPPED);

        ServiceContainer started = serversService.setContainerStatus(operator, created, ContainerStatus.RUNNING);
        assertThat(started.getStatus()).isEqualTo(ContainerStatus.RUNNING);

        var dupPort = new ServiceContainer();
        dupPort.setServerId(managedSrv.getId());
        dupPort.setName("traefik");
        dupPort.setPort(80);
        assertThatThrownBy(() -> serversService.createContainer(operator, dupPort))
                .isInstanceOf(ConflictException.class);

        assertThatThrownBy(() -> serversService.setContainerStatus(viewer, started, ContainerStatus.STOPPED))
                .isInstanceOf(BadRequestException.class);

        var forbiddenCnt = new ServiceContainer();
        forbiddenCnt.setServerId(readOnlySrv.getId());
        forbiddenCnt.setName("redis");
        assertThatThrownBy(() -> serversService.createContainer(operator, forbiddenCnt))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void locationsAndTagsCrudRequireAdminAndFilterServersCorrectly() {
        var admin = toPrincipal(createUser("adm", "adm@metrix.local", UserRole.ADMIN));
        var operator = toPrincipal(createUser("op", "op@metrix.local", UserRole.OPERATOR));

        var loc = new Location();
        loc.setName("Main Rack");
        loc.setRoomNumber("A1");
        Location savedLoc = serversService.saveLocation(admin, loc);

        var tag = new Tag();
        tag.setName("prod");
        tag.setColorHex("#ef4444");
        Tag savedTag = serversService.saveTag(admin, tag);

        assertThatThrownBy(() -> serversService.saveTag(operator, tag))
                .isInstanceOf(BadRequestException.class);

        var s1 = serversService.createServer(admin, buildServer("proxmox-01", "10.8.3.1", savedLoc, Set.of(savedTag)));
        var s2 = serversService.createServer(admin, buildServer("nas-01", "10.8.3.2", null, Set.of()));

        List<Server> all = List.of(s1, s2);
        assertThat(serversService.filterServers(all, "proxmox", savedLoc.getId(), savedTag.getId()))
                .extracting(Server::getId)
                .containsExactly(s1.getId());
        assertThat(serversService.filterServers(all, "10.8.3.2", null, null))
                .extracting(Server::getId)
                .containsExactly(s2.getId());
    }

    @Test
    void serversViewFxmlExistsOnClasspath() {
        assertThat(ServersServiceTest.class.getResource("/fxml/ServersView.fxml")).isNotNull();
    }

    private Server buildServer(String name, String ip, Location loc, Set<Tag> tags) {
        var s = new Server();
        s.setName(name);
        s.setIpAddress(ip);
        s.setOs("Ubuntu 24.04");
        s.setCpuCores(4);
        s.setTotalRamGb(16);
        s.setTotalDiskGb(500);
        s.setStatus(ServerStatus.ONLINE);
        s.setPollingEnabled(true);
        s.setLocation(loc);
        s.setTags(tags);
        return s;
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