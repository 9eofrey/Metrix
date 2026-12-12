package sk.upjs.ics.metrix.engine;

import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.ServerStatus;

public sealed interface MetrixEvent permits
        MetrixEvent.DatabaseStatusChanged,
        MetrixEvent.IncidentChanged,
        MetrixEvent.MetricCollected,
        MetrixEvent.PollingIntervalChanged,
        MetrixEvent.ServerUpdated {


    enum ChangeType {
        CREATED,
        ACKNOWLEDGED,
        RESOLVED,
        DELETED
    }


    record MetricCollected(MetricLog metricLog) implements MetrixEvent {
    }


    record IncidentChanged(Incident incident, ChangeType changeType) implements MetrixEvent {
    }


    record ServerUpdated(Long serverId, ServerStatus status) implements MetrixEvent {
    }


    record PollingIntervalChanged(int intervalSeconds) implements MetrixEvent {
    }

    record DatabaseStatusChanged(boolean connected, String message) implements MetrixEvent {
    }
}