package sk.upjs.ics.metrix.containers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresServiceContainerDaoTest extends AbstractTimescaleContainerTest {

    private ServiceContainerDao containerDao;
    private ServerDao serverDao;

    @BeforeEach
    void setUp() {
        containerDao = Factory.INSTANCE.getServiceContainerDao();
        serverDao = Factory.INSTANCE.getServerDao();
    }

    @Test
    void createFindAllAndFindByServerId() {
        var srv1 = createServer("edge-01", "10.1.0.1");
        var srv2 = createServer("db-01", "10.1.0.2");

        var redis = containerDao.create(buildContainer(srv1.getId(), "redis", "redis:7-alpine", 6379, ContainerStatus.RUNNING));
        var nginx = containerDao.create(buildContainer(srv1.getId(), "nginx", null, 80, null));
        var postgres = containerDao.create(buildContainer(srv2.getId(), "timescaledb", "timescale/timescaledb:latest-pg15", 5432, ContainerStatus.RUNNING));

        assertThat(redis.getId()).isPositive();
        assertThat(redis.getUpdatedAt()).isNotNull();

        assertThat(nginx.getImage()).isEqualTo("alpine:latest");
        assertThat(nginx.getStatus()).isEqualTo(ContainerStatus.STOPPED);

        assertThat(containerDao.findByServerId(srv1.getId()))
                .extracting(ServiceContainer::getName)
                .containsExactly("nginx", "redis");

        assertThat(containerDao.findAll()).hasSize(3);
        assertThat(containerDao.findById(postgres.getId()).getPort()).isEqualTo(5432);
    }

    @Test
    void allowsMultipleInternalContainersWithNullPortOnSameServer() {
        var srv = createServer("worker-node", "10.1.0.10");

        var workerA = containerDao.create(buildContainer(srv.getId(), "sync-worker", "metrix/worker:1", null, ContainerStatus.RUNNING));
        var workerB = containerDao.create(buildContainer(srv.getId(), "cleanup-worker", "metrix/worker:1", null, ContainerStatus.STOPPED));

        assertThat(workerA.getPort()).isNull();
        assertThat(workerB.getPort()).isNull();
        assertThat(containerDao.findByServerId(srv.getId())).hasSize(2);
    }

    @Test
    void rejectsDuplicateNameOrPortOnSameServerButAllowsOnDifferentServers() {
        var srv1 = createServer("srv-a", "10.1.0.20");
        var srv2 = createServer("srv-b", "10.1.0.21");

        containerDao.create(buildContainer(srv1.getId(), "nginx", "nginx:1.27", 80, ContainerStatus.RUNNING));

        var dupName = buildContainer(srv1.getId(), "nginx", "nginx:1.27", 8080, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(dupName))
                .isInstanceOf(ConflictException.class);

        var dupPort = buildContainer(srv1.getId(), "traefik", "traefik:v3", 80, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(dupPort))
                .isInstanceOf(ConflictException.class);

        var onOtherServer = containerDao.create(buildContainer(srv2.getId(), "nginx", "nginx:1.27", 80, ContainerStatus.RUNNING));
        assertThat(onOtherServer.getId()).isPositive();
    }

    @Test
    void rejectsInvalidPortBlankNameAndMissingServer() {
        var srv = createServer("srv-val", "10.1.0.30");

        var portZero = buildContainer(srv.getId(), "bad-port-low", "alpine", 0, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(portZero))
                .isInstanceOf(BadRequestException.class);

        var portTooHigh = buildContainer(srv.getId(), "bad-port-high", "alpine", 70000, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(portTooHigh))
                .isInstanceOf(BadRequestException.class);

        var blankName = buildContainer(srv.getId(), "   ", "alpine", 8080, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(blankName))
                .isInstanceOf(BadRequestException.class);

        var unknownServer = buildContainer(9999L, "orphan", "alpine", 8080, ContainerStatus.STOPPED);
        assertThatThrownBy(() -> containerDao.create(unknownServer))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateUpdateStatusAndDelete() {
        var srv = createServer("srv-upd", "10.1.0.40");
        var created = containerDao.create(buildContainer(srv.getId(), "api", "metrix/api:1.0", 8080, ContainerStatus.STOPPED));

        created.setName("api-v2");
        created.setImage("metrix/api:2.0");
        created.setPort(8443);
        created.setStatus(ContainerStatus.RUNNING);

        var updated = containerDao.update(created);
        assertThat(updated.getName()).isEqualTo("api-v2");
        assertThat(updated.getImage()).isEqualTo("metrix/api:2.0");
        assertThat(updated.getPort()).isEqualTo(8443);
        assertThat(updated.getStatus()).isEqualTo(ContainerStatus.RUNNING);

        // Швидке перемикання статусу (Start / Stop / Crashed)
        containerDao.updateStatus(updated.getId(), ContainerStatus.CRASHED);
        assertThat(containerDao.findById(updated.getId()).getStatus()).isEqualTo(ContainerStatus.CRASHED);

        assertThatThrownBy(() -> containerDao.updateStatus(9999L, ContainerStatus.RUNNING))
                .isInstanceOf(NotFoundException.class);

        containerDao.delete(updated.getId());
        assertThatThrownBy(() -> containerDao.findById(updated.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void deletingServerCascadesToContainers() {
        var srv = createServer("srv-cascade", "10.1.0.50");
        var c1 = containerDao.create(buildContainer(srv.getId(), "minio", "minio/minio", 9000, ContainerStatus.RUNNING));

        serverDao.delete(srv.getId());

        assertThat(containerDao.findByServerId(srv.getId())).isEmpty();
        assertThatThrownBy(() -> containerDao.findById(c1.getId()))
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

    private ServiceContainer buildContainer(Long serverId, String name, String image, Integer port, ContainerStatus status) {
        var container = new ServiceContainer();
        container.setServerId(serverId);
        container.setName(name);
        container.setImage(image);
        container.setPort(port);
        container.setStatus(status);
        return container;
    }
}