package sk.upjs.ics.metrix.engine;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;

import java.time.Instant;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricSimulatorTest {

    private static final Instant T0 = Instant.parse("2026-12-05T18:00:00Z");

    @Test
    void generatesValuesWithinValidDatabaseRangesOverManyTicks() {
        var simulator = new MetricSimulator(new Random(42L));
        var server = buildServer(1L);

        for (int i = 0; i < 100; i++) {
            MetricLog log = simulator.nextSample(server, T0.plusSeconds(i * 2L));
            assertThat(log.serverId()).isEqualTo(1L);
            assertThat(log.cpuUsage()).isBetween(0.0, 100.0);
            assertThat(log.ramUsage()).isBetween(0.0, 100.0);
            assertThat(log.diskUsage()).isBetween(0.0, 100.0);
            assertThat(log.temperature()).isBetween(-50.0, 150.0);
        }
    }

    @Test
    void triggerSpikeProducesHighCpuAndTemperatureForExactTickCount() {
        var simulator = new MetricSimulator(new Random(7L));
        var server = buildServer(2L);

        simulator.triggerSpike(2L, 3);
        assertThat(simulator.isSpiking(2L)).isTrue();

        for (int i = 0; i < 3; i++) {
            MetricLog spikeSample = simulator.nextSample(server, T0.plusSeconds(i));
            assertThat(spikeSample.cpuUsage()).isGreaterThanOrEqualTo(92.0);
            assertThat(spikeSample.temperature()).isGreaterThanOrEqualTo(82.0);
        }

        // Після 3 тиків прапорець спайку знімається
        assertThat(simulator.isSpiking(2L)).isFalse();
        MetricLog afterSpike = simulator.nextSample(server, T0.plusSeconds(10));
        assertThat(afterSpike.cpuUsage()).isLessThan(92.0);
    }

    @Test
    void seedFromLatestContinuesNearPreviousValues() {
        var simulator = new MetricSimulator(new Random(99L));
        var server = buildServer(5L);

        simulator.seedFromLatest(5L, new MetricLog(T0.minusSeconds(10), 5L, 70.0, 80.0, 65.0, 62.0));
        MetricLog next = simulator.nextSample(server, T0);

        assertThat(next.cpuUsage()).isBetween(60.0, 80.0);
        assertThat(next.ramUsage()).isBetween(75.0, 85.0);
        assertThat(next.diskUsage()).isBetween(64.0, 66.0);
    }

    @Test
    void rejectsInvalidArguments() {
        var simulator = new MetricSimulator();
        assertThatThrownBy(() -> simulator.nextSample(null, T0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> simulator.triggerSpike(null, 3))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> simulator.triggerSpike(1L, 0))
                .isInstanceOf(BadRequestException.class);
    }

    private Server buildServer(Long id) {
        var server = new Server();
        server.setId(id);
        server.setName("sim-" + id);
        return server;
    }
}