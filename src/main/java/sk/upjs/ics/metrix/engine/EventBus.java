package sk.upjs.ics.metrix.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class EventBus {

    private static final Logger log = LoggerFactory.getLogger(EventBus.class);

    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private final Map<Class<?>, List<Consumer<?>>> subscribers = new ConcurrentHashMap<>();

    public <T extends MetrixEvent> Subscription subscribe(Class<T> eventType, Consumer<T> listener) {
        Objects.requireNonNull(eventType, "Event type cannot be null");
        Objects.requireNonNull(listener, "Listener cannot be null");

        List<Consumer<?>> list = subscribers.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>());
        list.add(listener);

        return () -> list.remove(listener);
    }

    @SuppressWarnings("unchecked")
    public <T extends MetrixEvent> void publish(T event) {
        Objects.requireNonNull(event, "Event cannot be null");

        List<Consumer<?>> list = subscribers.get(event.getClass());
        if (list == null || list.isEmpty()) {
            return;
        }

        for (Consumer<?> rawListener : list) {
            try {
                ((Consumer<T>) rawListener).accept(event);
            } catch (Exception e) {

                log.atError()
                        .addKeyValue("eventType", event.getClass().getSimpleName())
                        .setCause(e)
                        .log("Unhandled exception in EventBus listener");
            }
        }
    }

    public int subscriberCount(Class<? extends MetrixEvent> eventType) {
        List<Consumer<?>> list = subscribers.get(eventType);
        return list == null ? 0 : list.size();
    }

    public void clear() {
        subscribers.clear();
    }

    record DatabaseStatusChanged(boolean connected, String message) implements MetrixEvent {
    }
}