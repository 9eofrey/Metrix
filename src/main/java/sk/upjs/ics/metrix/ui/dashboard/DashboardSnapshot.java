package sk.upjs.ics.metrix.ui.dashboard;

import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.tags.Tag;

import java.util.List;
import java.util.Map;

public record DashboardSnapshot(
        DashboardKpi kpi,
        List<Server> servers,
        Map<Long, MetricLog> latestMetrics,
        List<Tag> tags,
        List<Incident> recentIncidents
) {
}