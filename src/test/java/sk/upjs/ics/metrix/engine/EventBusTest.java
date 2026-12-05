package sk.upjs.ics.metrix.engine;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.ServerStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class EventBusTest {

    @Test
    void deliversEventsOnlyToMatchingSubscribers() {
        var bus = new EventBus();
        var receivedMetrics = new ArrayList<MetricLog>();
        var receivedStatuses = new ArrayList<ServerStatus>();

        bus.subscribe(MetrixEvent.MetricCollected.class, e -> receivedMetrics.add(e.metricLog()));
        bus.subscribe(MetrixEvent.ServerUpdated.class, e -> receivedStatuses.add(e.status()));

        var sample = new MetricLog(Instant.now(), 1L, 42.0, 55.0, 60.0, 50.0);
        bus.publish(new MetrixEvent.MetricCollected(sample));

        assertThat(receivedMetrics).containsExactly(sample);
        assertThat(receivedStatuses).isEmpty();
    }

    @Test
    void unsubscribeStopsReceivingEvents() {
        var bus = new EventBus();
        var counter = new AtomicInteger();

        EventBus.Subscription sub = bus.subscribe(
                MetrixEvent.PollingIntervalChanged.class,
                e -> counter.addAndGet(e.intervalSeconds())
        );

        bus.publish(new MetrixEvent.PollingIntervalChanged(2));
        assertThat(counter.get()).isEqualTo(2);
        assertThat(bus.subscriberCount(MetrixEvent.PollingIntervalChanged.class)).isEqualTo(1);

        sub.close();
        bus.publish(new MetrixEvent.PollingIntervalChanged(5));
        assertThat(counter.get()).isEqualTo(2);
        assertThat(bus.subscriberCount(MetrixEvent.PollingIntervalChanged.class)).isZero();
    }

    @Test
    void isolatesExceptionsThrownBySingleListener() {
        var bus = new EventBus();
        var healthyListenerCalls = new AtomicInteger();

        bus.subscribe(MetrixEvent.DatabaseStatusChanged.class, e -> {
            throw new IllegalStateException("Simulated UI failure");
        });
        bus.subscribe(MetrixEvent.DatabaseStatusChanged.class, e -> healthyListenerCalls.incrementAndGet());

        bus.publish(new MetrixEvent.DatabaseStatusChanged(false, "Connection lost"));

        assertThat(healthyListenerCalls.get()).isEqualTo(1);
    }

    @Test
    void supportsConcurrentPublishingAndSubscribingSafely() throws InterruptedException {
        var bus = new EventBus();
        var received = new AtomicInteger();
        int totalEvents = 200;
        var latch = new CountDownLatch(totalEvents);

        bus.subscribe(MetrixEvent.PollingIntervalChanged.class, e -> {
            received.incrementAndGet();
            latch.countDown();
        });

        try (var pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < totalEvents; i++) {
                pool.submit(() -> bus.publish(new MetrixEvent.PollingIntervalChanged(1)));
            }
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(received.get()).isEqualTo(totalEvents);
    }
}