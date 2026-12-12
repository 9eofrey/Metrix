package sk.upjs.ics.metrix.metrics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PostgresMetricLogDaoTest extends AbstractTimescaleContainerTest {

    private MetricLogDao metricDao;
    private ServerDao serverDao;

    @BeforeEach
    void setUp() {
        metricDao = Factory.INSTANCE.getMetricLogDao();
        serverDao = Factory.INSTANCE.getServerDao();
    }

    @Test
    void insertAndFindLatestByServerIdReturnsMostRecentSample() {
        var srv = createServer("proxmox-01", "10.4.0.1");
        assertThat(metricDao.findLatestByServerId(srv.getId())).isEmpty();

        var t1 = Instant.parse("2026-12-01T10:00:00Z");
        var t2 = Instant.parse("2026-12-01T10:05:00Z");

        metricDao.insert(new MetricLog(t1, srv.getId(), 35.0, 50.0, 40.0, 48.5));
        metricDao.insert(new MetricLog(t2, srv.getId(), 62.5, 55.0, 40.2, 54.0));

        var latest = metricDao.findLatestByServerId(srv.getId());
        assertThat(latest).isPresent();
        assertThat(latest.get().time()).isEqualTo(t2);
        assertThat(latest.get().cpuUsage()).isEqualTo(62.5);
        assertThat(latest.get().temperature()).isEqualTo(54.0);

        metricDao.insert(new MetricLog(t2, srv.getId(), 70.0, 56.0, 40.5, null));
        var updated = metricDao.findLatestByServerId(srv.getId()).orElseThrow();
        assertThat(updated.cpuUsage()).isEqualTo(70.0);
        assertThat(updated.temperature()).isNull();
    }

    @Test
    void insertBatchAndFindLatestForAllServers() {
        var srv1 = createServer("node-a", "10.4.0.10");
        var srv2 = createServer("node-b", "10.4.0.11");
        var srvNoData = createServer("node-c", "10.4.0.12");

        var t1 = Instant.parse("2026-12-01T12:00:00Z");
        var t2 = Instant.parse("2026-12-01T12:01:00Z");

        metricDao.insertBatch(List.of(
                new MetricLog(t1, srv1.getId(), 20.0, 30.0, 50.0, 40.0),
                new MetricLog(t2, srv1.getId(), 45.0, 35.0, 50.1, 44.0),
                new MetricLog(t1, srv2.getId(), 80.0, 75.0, 60.0, 68.0)
        ));

        var latestMap = metricDao.findLatestForAllServers();
        assertThat(latestMap).containsOnlyKeys(srv1.getId(), srv2.getId());
        assertThat(latestMap).doesNotContainKey(srvNoData.getId());
        assertThat(latestMap.get(srv1.getId()).cpuUsage()).isEqualTo(45.0);
        assertThat(latestMap.get(srv2.getId()).cpuUsage()).isEqualTo(80.0);
    }

    @Test
    void findBucketedStatsAggregatesUsingTimescaleTimeBucket() {
        var srv = createServer("analytics-node", "10.4.0.20");
        var otherSrv = createServer("other-node", "10.4.0.21");

        metricDao.insertBatch(List.of(
                new MetricLog(Instant.parse("2026-12-01T10:10:00Z"), srv.getId(), 20.0, 40.0, 50.0, 50.0),
                new MetricLog(Instant.parse("2026-12-01T10:40:00Z"), srv.getId(), 40.0, 60.0, 52.0, 60.0),
                new MetricLog(Instant.parse("2026-12-01T11:15:00Z"), srv.getId(), 60.0, 70.0, 54.0, null),
                new MetricLog(Instant.parse("2026-12-01T11:45:00Z"), srv.getId(), 90.0, 80.0, 56.0, 80.0),
                new MetricLog(Instant.parse("2026-12-01T10:20:00Z"), otherSrv.getId(), 99.0, 99.0, 99.0, 95.0)
        ));

        var buckets = metricDao.findBucketedStats(
                srv.getId(),
                Instant.parse("2026-12-01T10:00:00Z"),
                Instant.parse("2026-12-01T12:00:00Z"),
                "1 hour"
        );

        assertThat(buckets).hasSize(2);

        var hour10 = buckets.get(0);
        assertThat(hour10.bucketTime()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
        assertThat(hour10.avgCpu()).isCloseTo(30.0, within(0.01));
        assertThat(hour10.maxCpu()).isCloseTo(40.0, within(0.01));
        assertThat(hour10.avgRam()).isCloseTo(50.0, within(0.01));
        assertThat(hour10.maxRam()).isCloseTo(60.0, within(0.01));
        assertThat(hour10.avgDisk()).isCloseTo(51.0, within(0.01));
        assertThat(hour10.avgTemperature()).isCloseTo(55.0, within(0.01));
        assertThat(hour10.maxTemperature()).isCloseTo(60.0, within(0.01));
        var hour11 = buckets.get(1);
        assertThat(hour11.bucketTime()).isEqualTo(Instant.parse("2026-12-01T11:00:00Z"));
        assertThat(hour11.avgCpu()).isCloseTo(75.0, within(0.01));
        assertThat(hour11.maxCpu()).isCloseTo(90.0, within(0.01));
        assertThat(hour11.avgTemperature()).isCloseTo(80.0, within(0.01));
        assertThat(hour11.maxTemperature()).isCloseTo(80.0, within(0.01));
    }

    @Test
    void findOverallStatsHandlesDataNullTemperaturesAndEmptyRanges() {
        var srv = createServer("stats-node", "10.4.0.30");
        var from = Instant.parse("2026-12-01T08:00:00Z");
        var to = Instant.parse("2026-12-01T09:00:00Z");
        assertThat(metricDao.findOverallStats(srv.getId(), from, to)).isEmpty();

        metricDao.insertBatch(List.of(
                new MetricLog(Instant.parse("2026-12-01T08:10:00Z"), srv.getId(), 10.0, 20.0, 30.0, null),
                new MetricLog(Instant.parse("2026-12-01T08:50:00Z"), srv.getId(), 50.0, 60.0, 40.0, null)
        ));

        var stats = metricDao.findOverallStats(srv.getId(), from, to);
        assertThat(stats).isPresent();
        assertThat(stats.get().avgCpu()).isCloseTo(30.0, within(0.01));
        assertThat(stats.get().maxCpu()).isCloseTo(50.0, within(0.01));
        assertThat(stats.get().avgRam()).isCloseTo(40.0, within(0.01));
        assertThat(stats.get().maxRam()).isCloseTo(60.0, within(0.01));
        assertThat(stats.get().avgDisk()).isCloseTo(35.0, within(0.01));
        assertThat(stats.get().avgTemperature()).isNull();
        assertThat(stats.get().maxTemperature()).isNull();
    }

    @Test
    void rejectsOutOfRangeMetricsInvalidTimeRangeAndBadBucketInterval() {
        var srv = createServer("val-node", "10.4.0.40");
        var now = Instant.parse("2026-12-01T15:00:00Z");

        assertThatThrownBy(() -> metricDao.insert(new MetricLog(now, srv.getId(), 105.0, 50.0, 50.0, 45.0)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> metricDao.insert(new MetricLog(now, srv.getId(), 50.0, -1.0, 50.0, 45.0)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> metricDao.insert(new MetricLog(now, srv.getId(), 50.0, 50.0, 50.0, 200.0)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> metricDao.insert(new MetricLog(now, 9999L, 50.0, 50.0, 50.0, 45.0)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> metricDao.findOverallStats(srv.getId(), now.plusSeconds(60), now))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> metricDao.findBucketedStats(srv.getId(), now.minusSeconds(60), now, "1 hour; DROP TABLE servers"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void deletingServerCascadesMetricLogs() {
        var srv = createServer("cascade-metrics", "10.4.0.50");
        metricDao.insert(new MetricLog(Instant.parse("2026-12-01T16:00:00Z"), srv.getId(), 42.0, 42.0, 42.0, 42.0));

        serverDao.delete(srv.getId());

        assertThat(metricDao.findLatestByServerId(srv.getId())).isEmpty();
    }

    private Server createServer(String name, String ip) {
        var server = new Server();
        server.setName(name);
        server.setIpAddress(ip);
        server.setCpuCores(4);
        server.setTotalRamGb(16);
        server.setTotalDiskGb(500);
        server.setStatus(ServerStatus.ONLINE);
        server.setPollingEnabled(true);
        return serverDao.create(server);
    }
}