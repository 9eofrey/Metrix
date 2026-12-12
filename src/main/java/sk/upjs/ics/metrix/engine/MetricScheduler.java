package sk.upjs.ics.metrix.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.alerts.AlertEngine;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MetricScheduler {

    public static final int DEFAULT_INTERVAL_SECONDS = 2;
    private static final Set<Integer> ALLOWED_INTERVALS = Set.of(1, 2, 5);

    private static final Logger log = LoggerFactory.getLogger(MetricScheduler.class);

    private final ServerDao serverDao;
    private final MetricLogDao metricLogDao;
    private final AlertEngine alertEngine;
    private final MetricCollector collector;
    private final EventBus eventBus;

    private final Object lifecycleLock = new Object();
    private final AtomicBoolean dbConnected = new AtomicBoolean(true);

    private volatile int intervalSeconds = DEFAULT_INTERVAL_SECONDS;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> scheduledTask;
    private EventBus.Subscription intervalSubscription;

    public MetricScheduler(
            ServerDao serverDao,
            MetricLogDao metricLogDao,
            AlertEngine alertEngine,
            MetricCollector collector,
            EventBus eventBus
    ) {
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.metricLogDao = Objects.requireNonNull(metricLogDao, "metricLogDao cannot be null");
        this.alertEngine = Objects.requireNonNull(alertEngine, "alertEngine cannot be null");
        this.collector = Objects.requireNonNull(collector, "collector cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    public void start() {
        start(this.intervalSeconds);
    }

    public void start(int intervalSeconds) {
        validateInterval(intervalSeconds);
        synchronized (lifecycleLock) {
            this.intervalSeconds = intervalSeconds;
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                    var thread = new Thread(runnable, "metrix-metric-scheduler");
                    thread.setDaemon(true);
                    return thread;
                });
            }
            if (intervalSubscription == null) {
                intervalSubscription = eventBus.subscribe(
                        MetrixEvent.PollingIntervalChanged.class,
                        event -> setIntervalSeconds(event.intervalSeconds())
                );
            }
            seedCollectorFromDatabase();
            scheduleTaskLocked(0L);
            log.atInfo().addKeyValue("intervalSec", this.intervalSeconds)
                    .log("MetricScheduler started");
        }
    }

    public void setIntervalSeconds(int newIntervalSeconds) {
        validateInterval(newIntervalSeconds);
        synchronized (lifecycleLock) {
            if (this.intervalSeconds == newIntervalSeconds && isRunningLocked()) {
                return;
            }
            this.intervalSeconds = newIntervalSeconds;
            if (isRunningLocked()) {
                scheduleTaskLocked(newIntervalSeconds);
                log.atInfo().addKeyValue("intervalSec", newIntervalSeconds)
                        .log("MetricScheduler interval updated");
            }
        }
    }

    public void stop() {
        synchronized (lifecycleLock) {
            if (intervalSubscription != null) {
                intervalSubscription.close();
                intervalSubscription = null;
            }
            if (scheduledTask != null) {
                scheduledTask.cancel(false);
                scheduledTask = null;
            }
            if (executor != null) {
                log.info("Stopping MetricScheduler");
                executor.shutdown();
                try {
                    if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                        executor.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    executor.shutdownNow();
                }
                executor = null;
            }
        }
    }

    public boolean isRunning() {
        synchronized (lifecycleLock) {
            return isRunningLocked();
        }
    }

    public int getIntervalSeconds() {
        return intervalSeconds;
    }

    public void triggerSpike(Long serverId, int durationTicks) {
        collector.triggerSpike(serverId, durationTicks);
    }

    public List<MetricLog> collectOnce() {
        try {
            List<Server> activeServers = serverDao.findAllPollingEnabled();
            if (activeServers.isEmpty()) {
                markDatabaseConnected();
                return List.of();
            }

            Instant now = Instant.now();
            var successfulServers = new ArrayList<Server>(activeServers.size());
            var collected = new ArrayList<MetricLog>(activeServers.size());

            for (Server server : activeServers) {
                try {
                    MetricLog sample = collector.collect(server, now);
                    if (sample != null) {
                        successfulServers.add(server);
                        collected.add(sample);
                    }
                } catch (Exception serverEx) {
                    log.atWarn()
                            .addKeyValue("serverId", server.getId())
                            .addKeyValue("serverName", server.getName())
                            .setCause(serverEx)
                            .log("Failed to collect telemetry from server");
                }
            }

            if (!collected.isEmpty()) {
                metricLogDao.insertBatch(collected);
            }
            markDatabaseConnected();

            for (int i = 0; i < successfulServers.size(); i++) {
                Server server = successfulServers.get(i);
                MetricLog sample = collected.get(i);
                eventBus.publish(new MetrixEvent.MetricCollected(sample));
                alertEngine.evaluate(server, sample);
            }

            return collected;
        } catch (Exception e) {
            log.atError().setCause(e).log("Metric polling cycle failed");
            if (dbConnected.compareAndSet(true, false)) {
                String msg = (e.getMessage() != null && !e.getMessage().isBlank())
                        ? e.getMessage()
                        : e.getClass().getSimpleName();
                eventBus.publish(new MetrixEvent.DatabaseStatusChanged(false, msg));
            }
            return List.of();
        }
    }

    private void seedCollectorFromDatabase() {
        try {
            metricLogDao.findLatestForAllServers().forEach(collector::seedFromLatest);
        } catch (Exception e) {
            log.atWarn().setCause(e).log("Could not pre-seed MetricCollector from database; using defaults");
        }
    }

    private void markDatabaseConnected() {
        if (dbConnected.compareAndSet(false, true)) {
            log.info("Database connection restored");
            eventBus.publish(new MetrixEvent.DatabaseStatusChanged(true, "Connected"));
        }
    }

    private void scheduleTaskLocked(long initialDelaySeconds) {
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
        }
        scheduledTask = executor.scheduleWithFixedDelay(
                this::collectOnce,
                initialDelaySeconds,
                intervalSeconds,
                TimeUnit.SECONDS
        );
    }

    private boolean isRunningLocked() {
        return executor != null && !executor.isShutdown() && scheduledTask != null && !scheduledTask.isCancelled();
    }

    private void validateInterval(int seconds) {
        if (!ALLOWED_INTERVALS.contains(seconds)) {
            throw new BadRequestException("Polling interval must be 1, 2, or 5 seconds (got: " + seconds + ")");
        }
    }
}