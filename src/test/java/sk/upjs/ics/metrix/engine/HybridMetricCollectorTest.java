package sk.upjs.ics.metrix.engine;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;

import java.time.Instant;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class HybridMetricCollectorTest {

    @Test
    void routesLocalServerToDockerAndRemoteServerToSimulator() {
        var dockerCalls = new AtomicInteger();
        MetricCollector fakeDocker = (server, ts) -> {
            dockerCalls.incrementAndGet();
            return new MetricLog(ts, server.getId(), 12.5, 34.0, 20.0, 55.0);
        };
        var simulator = new MetricSimulator(new Random(42));
        var hybrid = new HybridMetricCollector(fakeDocker, simulator, Set.of("127.0.0.1", "localhost"));

        var localServer = new Server();
        localServer.setId(1L);
        localServer.setIpAddress("127.0.0.1");

        var remoteServer = new Server();
        remoteServer.setId(2L);
        remoteServer.setIpAddress("192.168.10.10");

        Instant now = Instant.parse("2026-12-12T12:00:00Z");

        MetricLog localSample = hybrid.collect(localServer, now);
        assertThat(dockerCalls.get()).isEqualTo(1);
        assertThat(localSample.cpuUsage()).isEqualTo(12.5);

        MetricLog remoteSample = hybrid.collect(remoteServer, now);
        assertThat(dockerCalls.get()).isEqualTo(1);
        assertThat(remoteSample.serverId()).isEqualTo(2L);
        assertThat(remoteSample.cpuUsage()).isBetween(0.0, 100.0);
    }

    @Test
    void usesSimulatorDuringLoadSpikeEvenOnLocalServer() {
        var dockerCalls = new AtomicInteger();
        MetricCollector fakeDocker = (server, ts) -> {
            dockerCalls.incrementAndGet();
            return new MetricLog(ts, server.getId(), 10.0, 20.0, 15.0, 45.0);
        };
        var simulator = new MetricSimulator(new Random(7));
        var hybrid = new HybridMetricCollector(fakeDocker, simulator, Set.of("127.0.0.1"));

        var localServer = new Server();
        localServer.setId(1L);
        localServer.setIpAddress("127.0.0.1");

        Instant now = Instant.parse("2026-12-12T12:00:00Z");

        hybrid.triggerSpike(1L, 1);
        MetricLog spikeSample = hybrid.collect(localServer, now);
        assertThat(dockerCalls.get()).isZero();
        assertThat(spikeSample.cpuUsage()).isGreaterThanOrEqualTo(92.0);

        MetricLog normalSample = hybrid.collect(localServer, now.plusSeconds(2));
        assertThat(dockerCalls.get()).isEqualTo(1);
        assertThat(normalSample.cpuUsage()).isEqualTo(10.0);
    }
}
