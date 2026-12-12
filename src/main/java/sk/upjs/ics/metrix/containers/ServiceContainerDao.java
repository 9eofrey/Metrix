package sk.upjs.ics.metrix.containers;

import java.util.List;

public interface ServiceContainerDao {

    List<ServiceContainer> findAll();

    List<ServiceContainer> findByServerId(Long serverId);

    ServiceContainer findById(Long id);

    ServiceContainer create(ServiceContainer container);

    ServiceContainer update(ServiceContainer container);

    void updateStatus(Long id, ContainerStatus status);

    void delete(Long id);
}