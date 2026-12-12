package sk.upjs.ics.metrix.metrics;

public record DashboardKpi(
        long totalServers,
        long onlineServers,
        long warningServers,
        long runningContainers,
        long openIncidents
) {
}