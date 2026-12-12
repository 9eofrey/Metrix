package sk.upjs.ics.metrix.ui.analytics;

import sk.upjs.ics.metrix.engine.MetricScheduler;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricBucketStats;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class AnalyticsService {
    public static final int DEFAULT_SPIKE_TICS = 5;
    public final ServerDao serverDao;
    public final MetricLogDao metricLogDao;
    public final MetricScheduler metricScheduler;

    public AnalyticsService(
            ServerDao serverDao,
            MetricLogDao metricLogDao,
            MetricScheduler metricScheduler
    ) {
        this.serverDao = Objects.requireNonNull(serverDao, "ServerDao can't be null");
        this.metricLogDao = Objects.requireNonNull(metricLogDao, "MetricLogDao can't be null");
        this.metricScheduler = Objects.requireNonNull(metricScheduler, "MetricLogScheduler can't be null");
    }

    public List<Server> loadAccessibleServers(Principal principal) {
        if (principal == null || principal.id() == null) {
            throw new BadRequestException("Authenticated principal is required");
        }
        return serverDao.findAccessibleByUser(principal.id());
    }

    public AnalyticsSnapshot loadAnalytics(Long serverId, AnalyticsTimeRange range) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        AnalyticsTimeRange effectiveRange = (range != null) ? range : AnalyticsTimeRange.LAST_15M;
        Instant to = Instant.now();
        Instant from = to.minus(effectiveRange.duration());

        List<MetricBucketStats> buckets = metricLogDao.findBucketedStats(
                serverId,
                from,
                to,
                effectiveRange.bucketInterval()
        );
        Optional<MetricBucketStats> overall = metricLogDao.findOverallStats(serverId, from, to);

        return new AnalyticsSnapshot(serverId, effectiveRange, buckets, overall);
    }

    public void triggerLoadSpike(Principal principal, Long serverId) {
        if (principal == null || !principal.canOperate()) {
            throw new BadRequestException("Only ADMIN or OPERATOR can simulate a load spike");
        }
        if (serverId==null){
            throw new BadRequestException("Served id can't be null");
        }
        metricScheduler.triggerSpike(serverId,DEFAULT_SPIKE_TICS);
    }


}

