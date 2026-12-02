package sk.upjs.ics.metrix.servers;

import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.users.AccessLevel;

import java.util.List;
import java.util.Map;

public interface ServerDao {

    List<Server> findAll();

    Page<Server> findAll(PageRequest pageRequest, String searchQuery, Long locationId, Long tagId);

    List<Server> findAccessibleByUser(Long userId);

    List<Server> findAllPollingEnabled();

    Server findById(Long id);

    Server create(Server server);

    Server update(Server server);

    void updateStatus(Long serverId, ServerStatus status);

    void updatePollingEnabled(Long serverId, boolean enabled);

    void grantAccess(Long userId, Long serverId, AccessLevel level);

    void revokeAccess(Long userId, Long serverId);

    Map<Long, AccessLevel> findUserAccessByServerId(Long serverId);

    DashboardKpi getDashboardKpi();

    void delete(Long id);
}