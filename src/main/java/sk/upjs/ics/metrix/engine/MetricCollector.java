package sk.upjs.ics.metrix.engine;

import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;

import java.time.Instant;

public interface MetricCollector {

    MetricLog collect(Server server, Instant timestamp);

    default void seedFromLatest(Long serverId, MetricLog latest) {
    }

    default void triggerSpike(Long serverId, int durationTicks) {
    }

    default void reset() {
    }
}