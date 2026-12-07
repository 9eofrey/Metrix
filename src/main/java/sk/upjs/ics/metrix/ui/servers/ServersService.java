package sk.upjs.ics.metrix.ui.servers;

import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.engine.Validators;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.locations.LocationDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class ServersService {

    private final ServerDao serverDao;
    private final ServiceContainerDao containerDao;
    private final LocationDao locationDao;
    private final TagDao tagDao;
    private final EventBus eventBus;

    public ServersService(
            ServerDao serverDao,
            ServiceContainerDao containerDao,
            LocationDao locationDao,
            TagDao tagDao,
            EventBus eventBus
    ) {
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.containerDao = Objects.requireNonNull(containerDao, "containerDao cannot be null");
        this.locationDao = Objects.requireNonNull(locationDao, "locationDao cannot be null");
        this.tagDao = Objects.requireNonNull(tagDao, "tagDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    public ServersSnapshot loadSnapshot(Principal principal) {
        requirePrincipal(principal);

        List<Server> servers = serverDao.findAccessibleByUser(principal.id());
        List<Location> locations = locationDao.findAll();
        List<Tag> tags = tagDao.findAll();

        Set<Long> manageableIds;
        if (principal.isAdmin()) {
            manageableIds = servers.stream().map(Server::getId).collect(Collectors.toSet());
        } else if (principal.canOperate()) {
            manageableIds = new HashSet<>();
            for (Server server : servers) {
                Map<Long, AccessLevel> accessMap = serverDao.findUserAccessByServerId(server.getId());
                if (accessMap.get(principal.id()) == AccessLevel.MANAGE) {
                    manageableIds.add(server.getId());
                }
            }
        } else {
            manageableIds = Set.of();
        }

        return new ServersSnapshot(servers, locations, tags, Set.copyOf(manageableIds));
    }

    public List<Server> filterServers(List<Server> servers, String searchQuery, Long locationId, Long tagId) {
        if (servers == null || servers.isEmpty()) {
            return List.of();
        }
        String query = (searchQuery == null) ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);

        return servers.stream()
                .filter(server -> {
                    if (!query.isEmpty()) {
                        boolean matchesName = server.getName() != null
                                && server.getName().toLowerCase(Locale.ROOT).contains(query);
                        boolean matchesIp = server.getIpAddress() != null
                                && server.getIpAddress().toLowerCase(Locale.ROOT).contains(query);
                        boolean matchesOs = server.getOs() != null
                                && server.getOs().toLowerCase(Locale.ROOT).contains(query);
                        if (!matchesName && !matchesIp && !matchesOs) {
                            return false;
                        }
                    }
                    if (locationId != null) {
                        if (server.getLocation() == null || !locationId.equals(server.getLocation().getId())) {
                            return false;
                        }
                    }
                    if (tagId != null) {
                        if (server.getTags() == null
                                || server.getTags().stream().noneMatch(t -> tagId.equals(t.getId()))) {
                            return false;
                        }
                    }
                    return true;
                })
                .toList();
    }

    public List<ServiceContainer> loadContainersForServer(Long serverId) {
        if (serverId == null) {
            return List.of();
        }
        return containerDao.findByServerId(serverId);
    }

    public Server createServer(Principal principal, Server server) {
        requireAdmin(principal);
        if (server == null) {
            throw new BadRequestException("Server cannot be null");
        }
        server.setIpAddress(Validators.requireValidIpAddress(server.getIpAddress()));
        Server created = serverDao.create(server);
        eventBus.publish(new MetrixEvent.ServerUpdated(created.getId(), created.getStatus()));
        return created;
    }

    public Server updateServer(Principal principal, Server server) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        requireCanManageServer(principal, server.getId());
        server.setIpAddress(Validators.requireValidIpAddress(server.getIpAddress()));
        Server updated = serverDao.update(server);
        eventBus.publish(new MetrixEvent.ServerUpdated(updated.getId(), updated.getStatus()));
        return updated;
    }

    public Server toggleMaintenanceMode(Principal principal, Server server) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server cannot be null");
        }
        requireCanManageServer(principal, server.getId());

        boolean enteringMaintenance = server.getStatus() != ServerStatus.MAINTENANCE;
        ServerStatus nextStatus = enteringMaintenance ? ServerStatus.MAINTENANCE : ServerStatus.ONLINE;
        boolean nextPolling = !enteringMaintenance;

        serverDao.updateStatus(server.getId(), nextStatus);
        serverDao.updatePollingEnabled(server.getId(), nextPolling);

        Server refreshed = serverDao.findById(server.getId());
        eventBus.publish(new MetrixEvent.ServerUpdated(refreshed.getId(), refreshed.getStatus()));
        return refreshed;
    }

    public void deleteServer(Principal principal, Long serverId) {
        requireAdmin(principal);
        serverDao.delete(serverId);
        eventBus.publish(new MetrixEvent.ServerUpdated(serverId, ServerStatus.OFFLINE));
    }

    public ServiceContainer createContainer(Principal principal, ServiceContainer container) {
        if (container == null || container.getServerId() == null) {
            throw new BadRequestException("Container and serverId cannot be null");
        }
        requireCanManageServer(principal, container.getServerId());
        Validators.requireValidPort(container.getPort());
        return containerDao.create(container);
    }

    public ServiceContainer updateContainer(Principal principal, ServiceContainer container) {
        if (container == null || container.getId() == null || container.getServerId() == null) {
            throw new BadRequestException("Container, id and serverId cannot be null");
        }
        requireCanManageServer(principal, container.getServerId());
        Validators.requireValidPort(container.getPort());
        return containerDao.update(container);
    }

    public ServiceContainer setContainerStatus(Principal principal, ServiceContainer container, ContainerStatus status) {
        if (container == null || container.getId() == null || container.getServerId() == null) {
            throw new BadRequestException("Container cannot be null");
        }
        requireCanManageServer(principal, container.getServerId());
        containerDao.updateStatus(container.getId(), status);
        return containerDao.findById(container.getId());
    }

    public void deleteContainer(Principal principal, ServiceContainer container) {
        if (container == null || container.getId() == null || container.getServerId() == null) {
            throw new BadRequestException("Container cannot be null");
        }
        requireCanManageServer(principal, container.getServerId());
        containerDao.delete(container.getId());
    }

    public Location saveLocation(Principal principal, Location location) {
        requireAdmin(principal);
        if (location == null) {
            throw new BadRequestException("Location cannot be null");
        }
        return (location.getId() == null) ? locationDao.create(location) : locationDao.update(location);
    }

    public void deleteLocation(Principal principal, Long locationId) {
        requireAdmin(principal);
        locationDao.delete(locationId);
    }

    public Tag saveTag(Principal principal, Tag tag) {
        requireAdmin(principal);
        if (tag == null) {
            throw new BadRequestException("Tag cannot be null");
        }
        tag.setColorHex(Validators.requireValidHexColor(tag.getColorHex()));
        return (tag.getId() == null) ? tagDao.create(tag) : tagDao.update(tag);
    }

    public void deleteTag(Principal principal, Long tagId) {
        requireAdmin(principal);
        tagDao.delete(tagId);
    }

    private void requirePrincipal(Principal principal) {
        if (principal == null || principal.id() == null) {
            throw new BadRequestException("Authenticated principal is required");
        }
    }

    private void requireAdmin(Principal principal) {
        requirePrincipal(principal);
        if (!principal.isAdmin()) {
            throw new BadRequestException("Administrator privileges are required for this operation");
        }
    }

    private void requireCanManageServer(Principal principal, Long serverId) {
        requirePrincipal(principal);
        if (principal.isAdmin()) {
            return;
        }
        if (!principal.canOperate()) {
            throw new BadRequestException("Read-only users cannot modify servers or containers");
        }
        Map<Long, AccessLevel> accessMap = serverDao.findUserAccessByServerId(serverId);
        if (accessMap.get(principal.id()) != AccessLevel.MANAGE) {
            throw new BadRequestException("Operator does not have MANAGE access on server " + serverId);
        }
    }
}