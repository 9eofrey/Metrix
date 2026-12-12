package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.common.RestPayloads;

import java.util.List;
import java.util.Objects;

public class RestServiceContainerDao implements ServiceContainerDao {

    private final RestClient client;

    public RestServiceContainerDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<ServiceContainer> findAll() {
        return client.get("/api/containers", new TypeReference<>() {});
    }

    @Override
    public List<ServiceContainer> findByServerId(Long serverId) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        return client.get("/api/containers?serverId=" + serverId, new TypeReference<>() {});
    }

    @Override
    public ServiceContainer findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Container id cannot be null");
        }
        return client.get("/api/containers/" + id, ServiceContainer.class);
    }

    @Override
    public ServiceContainer create(ServiceContainer container) {
        if (container == null) {
            throw new BadRequestException("Service container cannot be null");
        }
        return client.post("/api/containers", container, ServiceContainer.class);
    }

    @Override
    public ServiceContainer update(ServiceContainer container) {
        if (container == null || container.getId() == null) {
            throw new BadRequestException("Service container and id cannot be null");
        }
        return client.put("/api/containers/" + container.getId(), container, ServiceContainer.class);
    }

    @Override
    public void updateStatus(Long id, ContainerStatus status) {
        if (id == null || status == null) {
            throw new BadRequestException("Container id and status cannot be null");
        }
        client.patchVoid("/api/containers/" + id + "/status", new RestPayloads.ContainerStatusPayload(status));
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Container id cannot be null");
        }
        client.delete("/api/containers/" + id);
    }
}
