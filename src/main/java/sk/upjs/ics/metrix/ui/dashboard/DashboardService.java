package sk.upjs.ics.metrix.ui.dashboard;

import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class DashboardService {

    private static final int RECENT_INCIDENTS_FETCH_LIMIT = 20;
    private static final int RECENT_INCIDENTS_DISPLAY_LIMIT = 10;

    private final ServerDao serverDao;
    private final MetricLogDao metricLogDao;
    private final IncidentDao incidentDao;
    private final TagDao tagDao;

    public DashboardService(
            ServerDao serverDao,
            MetricLogDao metricLogDao,
            IncidentDao incidentDao,
            TagDao tagDao
    ) {
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.metricLogDao = Objects.requireNonNull(metricLogDao, "metricLogDao cannot be null");
        this.incidentDao = Objects.requireNonNull(incidentDao, "incidentDao cannot be null");
        this.tagDao = Objects.requireNonNull(tagDao, "tagDao cannot be null");
    }

    public DashboardSnapshot loadSnapshot(Principal principal) {
        if (principal == null || principal.id() == null) {
            throw new BadRequestException("Authenticated principal is required");
        }

        DashboardKpi kpi = serverDao.getDashboardKpi();
        List<Server> accessibleServers = serverDao.findAccessibleByUser(principal.id());
        Map<Long, MetricLog> latestMetrics = metricLogDao.findLatestForAllServers();
        List<Tag> tags = tagDao.findAll();

        Set<Long> accessibleServerIds = accessibleServers.stream()
                .map(Server::getId)
                .collect(Collectors.toSet());

        List<Incident> scopedIncidents = incidentDao.findRecent(RECENT_INCIDENTS_FETCH_LIMIT).stream()
                .filter(incident -> accessibleServerIds.contains(incident.getServerId()))
                .limit(RECENT_INCIDENTS_DISPLAY_LIMIT)
                .toList();

        return new DashboardSnapshot(kpi, accessibleServers, latestMetrics, tags, scopedIncidents);
    }

    public List<Server> filterServersByTag(List<Server> servers, Long tagId) {
        if (servers == null || servers.isEmpty()) {
            return List.of();
        }
        if (tagId == null) {
            return List.copyOf(servers);
        }
        return servers.stream()
                .filter(server -> server.getTags() != null
                        && server.getTags().stream().anyMatch(tag -> tagId.equals(tag.getId())))
                .toList();
    }
}