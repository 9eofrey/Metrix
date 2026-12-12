package sk.upjs.ics.metrix.docker;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.containers.ContainerStatus;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DockerStatsCalculatorTest {

    private static final String LINUX_STATS_JSON = """
            {
              "read": "2026-12-10T18:00:02.000000000Z",
              "preread": "2026-12-10T18:00:00.000000000Z",
              "cpu_stats": {
                "cpu_usage": {
                  "total_usage": 2500000000,
                  "percpu_usage": [625000000, 625000000, 625000000, 625000000]
                },
                "system_cpu_usage": 20000000000,
                "online_cpus": 4
              },
              "precpu_stats": {
                "cpu_usage": {
                  "total_usage": 2000000000
                },
                "system_cpu_usage": 18000000000,
                "online_cpus": 4
              },
              "memory_stats": {
                "usage": 2147483648,
                "stats": {
                  "inactive_file": 536870912
                },
                "limit": 17179869184
              }
            }
            """;

    private static final String WINDOWS_STATS_JSON = """
            {
              "read": "2026-12-10T18:00:02.000000000Z",
              "preread": "2026-12-10T18:00:00.000000000Z",
              "num_procs": 4,
              "cpu_stats": {
                "cpu_usage": {
                  "total_usage": 30000000
                }
              },
              "precpu_stats": {
                "cpu_usage": {
                  "total_usage": 10000000
                }
              },
              "memory_stats": {
                "privateworkingset": 1073741824
              }
            }
            """;

    @Test
    void parsesAndCalculatesLinuxCgroupsCpuAndMemory() {
        DockerContainerStats stats = DockerStatsCalculator.parseStats("c1", LINUX_STATS_JSON);

        // cpuDelta = 500_000_000, systemDelta = 2_000_000_000 => 25.0% of 4-core host
        double cpuPercent = DockerStatsCalculator.computeHostCpuPercent(stats, null, 4);
        assertThat(cpuPercent).isCloseTo(25.0, within(0.01));

        // 2 GiB usage - 0.5 GiB inactive_file = 1.5 GiB out of 16 GiB = 9.375%
        assertThat(stats.memoryUsedBytes()).isEqualTo(1610612736L);
        double ramPercent = DockerStatsCalculator.computeHostRamPercent(stats.memoryUsedBytes(), 16);
        assertThat(ramPercent).isCloseTo(9.375, within(0.01));
    }

    @Test
    void parsesAndCalculatesWindowsContainerCpuAndPrivateWorkingSet() {
        DockerContainerStats stats = DockerStatsCalculator.parseStats("win-c1", WINDOWS_STATS_JSON);

        // cpuDelta = 20_000_000 (100ns units = 2s), interval = 2s = 20_000_000 (100ns units), 4 cores => 25% of host
        double cpuPercent = DockerStatsCalculator.computeHostCpuPercent(stats, null, 4);
        assertThat(cpuPercent).isCloseTo(25.0, within(0.01));

        // 1 GiB private working set out of 8 GiB = 12.5%
        assertThat(stats.memoryUsedBytes()).isEqualTo(1073741824L);
        double ramPercent = DockerStatsCalculator.computeHostRamPercent(stats.memoryUsedBytes(), 8);
        assertThat(ramPercent).isCloseTo(12.5, within(0.01));
    }

    @Test
    void usesCachedPreviousCpuSampleWhenPreCpuStatsMissing() {
        var current = new DockerContainerStats(
                "c1", 2_500_000_000L, 0L, 20_000_000_000L, 0L, 4,
                Instant.parse("2026-12-10T18:00:02Z"), null, 0L, 0L
        );
        var previous = new DockerStatsCalculator.CpuSample(
                2_000_000_000L, 18_000_000_000L, Instant.parse("2026-12-10T18:00:00Z")
        );

        double cpu = DockerStatsCalculator.computeHostCpuPercent(current, previous, 4);
        assertThat(cpu).isCloseTo(25.0, within(0.01));
    }

    @Test
    void mapsContainerStatesAndExitCodesToContainerStatus() {
        assertThat(new DockerContainerInfo("1", "web", "nginx", "running", "Up 2 hours", 80, 0, 0).toContainerStatus())
                .isEqualTo(ContainerStatus.RUNNING);
        assertThat(new DockerContainerInfo("2", "job", "alpine", "exited", "Exited (0) 10 seconds ago", null, 0, 0).toContainerStatus())
                .isEqualTo(ContainerStatus.STOPPED);
        assertThat(new DockerContainerInfo("3", "worker", "app", "exited", "Exited (137) 1 minute ago", null, 0, 0).toContainerStatus())
                .isEqualTo(ContainerStatus.CRASHED);
        assertThat(new DockerContainerInfo("4", "dead", "app", "dead", "Dead", null, 0, 0).toContainerStatus())
                .isEqualTo(ContainerStatus.CRASHED);
    }
}