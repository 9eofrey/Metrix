package sk.upjs.ics.metrix.engine;

import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public class HybridMetricCollector implements MetricCollector {

    private final MetricCollector dockerCollector;
    private final MetricSimulator simulator;
    private final Set<String> localIps;

    public HybridMetricCollector(
            MetricCollector dockerCollector,
            MetricSimulator simulator,
            Set<String> localIps
    ) {
        this.dockerCollector = Objects.requireNonNull(dockerCollector, "dockerCollector cannot be null");
        this.simulator = Objects.requireNonNull(simulator, "simulator cannot be null");
        this.localIps = (localIps != null && !localIps.isEmpty())
                ? Set.copyOf(localIps)
                : Set.of("127.0.0.1", "::1", "localhost");
    }

    @Override
    public MetricLog collect(Server server, Instant timestamp) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        if (simulator.isSpiking(server.getId())) {
            return simulator.collect(server, timestamp);
        }
        if (isLocalServer(server)) {
            return dockerCollector.collect(server, timestamp);
        }
        return simulator.collect(server, timestamp);
    }

    @Override
    public void seedFromLatest(Long serverId, MetricLog latest) {
        simulator.seedFromLatest(serverId, latest);
    }

    @Override
    public void triggerSpike(Long serverId, int durationTicks) {
        simulator.triggerSpike(serverId, durationTicks);
    }

    @Override
    public void reset() {
        dockerCollector.reset();
        simulator.reset();
    }

    private boolean isLocalServer(Server server) {
        String ip = server.getIpAddress();
        if (ip == null || ip.isBlank()) {
            return false;
        }
        return localIps.contains(ip.trim().toLowerCase(Locale.ROOT));
    }
}
