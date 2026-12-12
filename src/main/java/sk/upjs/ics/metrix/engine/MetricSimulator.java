package sk.upjs.ics.metrix.engine;

import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates realistic and flawless metrics for servers (mean-reverting random walk)
 * supports manual start of peak usage (Load Spike) for alersts demonstration.
 */
public class MetricSimulator implements MetricCollector{

    private static final class ServerState {
        double baseCpu;
        double baseRam;
        double cpu;
        double ram;
        double disk;
        double temp;
        int spikeTicksRemaining;

        ServerState(double baseCpu, double baseRam, double disk, double temp) {
            this.baseCpu = baseCpu;
            this.baseRam = baseRam;
            this.cpu = baseCpu;
            this.ram = baseRam;
            this.disk = disk;
            this.temp = temp;
            this.spikeTicksRemaining = 0;
        }
    }

    private final Map<Long, ServerState> states = new ConcurrentHashMap<>();
    private final Random random;

    public MetricSimulator() {
        this(null);
    }

    /** Constructor with fixed Random for unit tests */
    public MetricSimulator(Random random) {
        this.random = random;
    }

    @Override
    public MetricLog collect(Server server, Instant timestamp) {
        return nextSample(server,timestamp);
    }

    /**
     * Initializes starting server with up-to-date data from DB
     */
    public void seedFromLatest(Long serverId, MetricLog latest) {
        if (serverId == null || latest == null) {
            return;
        }
        double temp = (latest.temperature() != null) ? latest.temperature() : 45.0;
        states.put(serverId, new ServerState(latest.cpuUsage(), latest.ramUsage(), latest.diskUsage(), temp));
    }

    /**
     * Starts artificial peak CPU Запускає штучний сплеск CPU (92–99%) and temperature(82–92°C) (ticks in parameter)
     * Called thread-safely from UI
     */
    public void triggerSpike(Long serverId, int durationTicks) {
        if (serverId == null) {
            throw new BadRequestException("Server id cannot be null");
        }
        if (durationTicks < 1) {
            throw new BadRequestException("Spike duration ticks must be at least 1");
        }
        ServerState state = states.computeIfAbsent(serverId, this::createDefaultState);
        synchronized (state) {
            state.spikeTicksRemaining = Math.max(state.spikeTicksRemaining, durationTicks);
        }
    }

    public MetricLog nextSample(Server server, Instant timestamp) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        Instant sampleTime = Objects.requireNonNullElseGet(timestamp, Instant::now);
        ServerState state = states.computeIfAbsent(server.getId(), this::createDefaultState);

        synchronized (state) {
            Random rng = (random != null) ? random : ThreadLocalRandom.current();

            if (state.spikeTicksRemaining > 0) {
                state.cpu = clamp(92.0 + rng.nextDouble() * 7.5, 0.0, 100.0);
                state.ram = clamp(Math.max(state.ram + 2.5, 86.0 + rng.nextDouble() * 8.0), 0.0, 100.0);
                state.disk = clamp(state.disk + rng.nextDouble() * 0.2, 5.0, 99.0);
                state.temp = clamp(82.0 + rng.nextDouble() * 10.0, 20.0, 110.0);
                state.spikeTicksRemaining--;
            } else {

                double cpuDrift = (state.baseCpu - state.cpu) * 0.20 + (rng.nextDouble() * 8.0 - 4.0);
                state.cpu = clamp(state.cpu + cpuDrift, 3.0, 96.0);

                double ramDrift = (state.baseRam - state.ram) * 0.15 + (rng.nextDouble() * 3.0 - 1.5);
                state.ram = clamp(state.ram + ramDrift, 10.0, 96.0);

                double diskDrift = rng.nextDouble() * 0.30 - 0.12;
                state.disk = clamp(state.disk + diskDrift, 5.0, 98.0);


                double targetTemp = 34.0 + state.cpu * 0.42;
                double tempDrift = (targetTemp - state.temp) * 0.30 + (rng.nextDouble() * 2.0 - 1.0);
                state.temp = clamp(state.temp + tempDrift, 25.0, 95.0);
            }

            return new MetricLog(
                    sampleTime,
                    server.getId(),
                    round2(state.cpu),
                    round2(state.ram),
                    round2(state.disk),
                    round2(state.temp)
            );
        }
    }

    public boolean isSpiking(Long serverId) {
        ServerState state = states.get(serverId);
        if (state == null) {
            return false;
        }
        synchronized (state) {
            return state.spikeTicksRemaining > 0;
        }
    }

    public void reset() {
        states.clear();
    }

    private ServerState createDefaultState(Long serverId) {
        int bucket = (int) Math.floorMod(serverId, 4);
        return switch (bucket) {
            case 0 -> new ServerState(32.0, 52.0, 48.0, 46.0);
            case 1 -> new ServerState(46.0, 66.0, 62.0, 53.0);
            case 2 -> new ServerState(58.0, 59.0, 41.0, 58.0);
            default -> new ServerState(24.0, 38.0, 74.0, 42.0);
        };
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}