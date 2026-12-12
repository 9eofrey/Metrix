package sk.upjs.ics.metrix.docker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetricCollector;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.servers.ServerStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class DockerMetricCollector implements MetricCollector {

    @FunctionalInterface
    public interface ThermalSensorReader {
        Double readCelsius();
    }

    private static final Logger log = LoggerFactory.getLogger(DockerMetricCollector.class);

    private final DockerEngineClient dockerClient;
    private final ServerDao serverDao;
    private final ServiceContainerDao containerDao;
    private final EventBus eventBus;
    private final OperatingSystem os;
    private final String configuredLocalHost;
    private final Set<String> localIps;
    private final int tcpPort;
    private final boolean syncContainers;
    private final ThermalSensorReader thermalSensorReader;

    private final Map<String, DockerStatsCalculator.CpuSample> previousCpuSamples = new ConcurrentHashMap<>();

    public DockerMetricCollector(
            DockerEngineClient dockerClient,
            ServerDao serverDao,
            ServiceContainerDao containerDao,
            EventBus eventBus,
            OperatingSystem os,
            String configuredLocalHost,
            Set<String> localIps,
            int tcpPort,
            boolean syncContainers
    ) {
        this(
                dockerClient,
                serverDao,
                containerDao,
                eventBus,
                os,
                configuredLocalHost,
                localIps,
                tcpPort,
                syncContainers,
                () -> readLinuxThermalZone(os)
        );
    }

    public DockerMetricCollector(
            DockerEngineClient dockerClient,
            ServerDao serverDao,
            ServiceContainerDao containerDao,
            EventBus eventBus,
            OperatingSystem os,
            String configuredLocalHost,
            Set<String> localIps,
            int tcpPort,
            boolean syncContainers,
            ThermalSensorReader thermalSensorReader
    ) {
        this.dockerClient = Objects.requireNonNull(dockerClient, "dockerClient cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.containerDao = Objects.requireNonNull(containerDao, "containerDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
        this.os = (os != null) ? os : OperatingSystem.detect();
        this.configuredLocalHost = configuredLocalHost;
        this.localIps = (localIps != null) ? Set.copyOf(localIps) : Set.of("127.0.0.1", "::1", "localhost");
        this.tcpPort = tcpPort;
        this.syncContainers = syncContainers;
        this.thermalSensorReader = (thermalSensorReader != null) ? thermalSensorReader : () -> null;
    }

    public static Set<String> parseLocalIpSet(String csv) {
        if (csv == null || csv.isBlank()) {
            return Set.of("127.0.0.1", "::1", "localhost");
        }
        var set = new HashSet<String>();
        for (String token : csv.split(",")) {
            String trimmed = token.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                set.add(trimmed);
            }
        }
        return Set.copyOf(set);
    }

    @Override
    public MetricLog collect(Server server, Instant timestamp) {
        if (server == null || server.getId() == null) {
            throw new BadRequestException("Server and server id cannot be null");
        }
        Instant sampleTime = (timestamp != null) ? timestamp : Instant.now();
        DockerEndpoint endpoint = DockerEndpoint.forServer(server, configuredLocalHost, localIps, tcpPort, os);

        List<DockerContainerInfo> containers;
        try {
            containers = dockerClient.listContainers(endpoint);
        } catch (IOException e) {
            markServerOffline(server);
            throw new IllegalStateException("Docker daemon unreachable at " + endpoint.target() + ": " + e.getMessage(), e);
        }

        if (server.getStatus() == ServerStatus.OFFLINE) {
            serverDao.updateStatus(server.getId(), ServerStatus.ONLINE);
            server.setStatus(ServerStatus.ONLINE);
            eventBus.publish(new MetrixEvent.ServerUpdated(server.getId(), ServerStatus.ONLINE));
        }

        if (syncContainers) {
            synchronizeServiceContainers(server.getId(), containers);
        }

        double totalCpuPercent = 0.0;
        long totalUsedRamBytes = 0L;
        long totalDiskBytes = 0L;

        for (DockerContainerInfo info : containers) {
            long containerDisk = (info.sizeRootFsBytes() > 0L) ? info.sizeRootFsBytes() : info.sizeRwBytes();
            totalDiskBytes += Math.max(0L, containerDisk);

            if (!info.isRunning()) {
                previousCpuSamples.remove(cacheKey(server.getId(), info.id()));
                continue;
            }

            try {
                DockerContainerStats stats = dockerClient.fetchContainerStats(endpoint, info.id());
                String key = cacheKey(server.getId(), info.id());
                DockerStatsCalculator.CpuSample previous = previousCpuSamples.get(key);

                totalCpuPercent += DockerStatsCalculator.computeHostCpuPercent(stats, previous, server.getCpuCores());
                totalUsedRamBytes += stats.memoryUsedBytes();

                previousCpuSamples.put(key, new DockerStatsCalculator.CpuSample(
                        stats.cpuTotalUsage(),
                        stats.systemCpuUsage(),
                        stats.readTime()
                ));
            } catch (IOException e) {
                log.atDebug()
                        .addKeyValue("serverId", server.getId())
                        .addKeyValue("container", info.name())
                        .setCause(e)
                        .log("Skipping stats for container that stopped during polling");
            }
        }

        double cpuUsage = round2(Math.min(100.0, Math.max(0.0, totalCpuPercent)));
        double ramUsage = round2(DockerStatsCalculator.computeHostRamPercent(totalUsedRamBytes, server.getTotalRamGb()));
        double diskUsage = round2(DockerStatsCalculator.computeHostDiskPercent(totalDiskBytes, server.getTotalDiskGb()));

        Double temperature = isLocalEndpoint(endpoint) ? sanitizeTemperature(thermalSensorReader.readCelsius()) : null;

        return new MetricLog(sampleTime, server.getId(), cpuUsage, ramUsage, diskUsage, temperature);
    }

    @Override
    public void reset() {
        previousCpuSamples.clear();
    }

    private void synchronizeServiceContainers(Long serverId, List<DockerContainerInfo> discovered) {
        List<ServiceContainer> existingList = containerDao.findByServerId(serverId);
        Map<String, ServiceContainer> existingByName = new HashMap<>();
        for (ServiceContainer sc : existingList) {
            existingByName.put(sc.getName(), sc);
        }

        Set<String> seenNames = new HashSet<>();
        for (DockerContainerInfo info : discovered) {
            String normalizedName = truncate(info.name(), 100);
            seenNames.add(normalizedName);

            ContainerStatus targetStatus = info.toContainerStatus();
            String normalizedImage = truncate(info.image(), 200);
            ServiceContainer existing = existingByName.get(normalizedName);

            if (existing == null) {
                var created = new ServiceContainer();
                created.setServerId(serverId);
                created.setName(normalizedName);
                created.setImage(normalizedImage);
                created.setPort(info.publicPort());
                created.setStatus(targetStatus);
                try {
                    containerDao.create(created);
                } catch (ConflictException portConflict) {
                    created.setPort(null);
                    containerDao.create(created);
                }
            } else {
                boolean changed = existing.getStatus() != targetStatus
                        || !Objects.equals(existing.getImage(), normalizedImage)
                        || !Objects.equals(existing.getPort(), info.publicPort());
                if (changed) {
                    existing.setImage(normalizedImage);
                    existing.setPort(info.publicPort());
                    existing.setStatus(targetStatus);
                    try {
                        containerDao.update(existing);
                    } catch (ConflictException portConflict) {
                        existing.setPort(null);
                        containerDao.update(existing);
                    }
                }
            }
        }

        for (ServiceContainer existing : existingList) {
            if (!seenNames.contains(existing.getName()) && existing.getStatus() != ContainerStatus.STOPPED) {
                containerDao.updateStatus(existing.getId(), ContainerStatus.STOPPED);
            }
        }
    }

    private void markServerOffline(Server server) {
        if (server.getStatus() != ServerStatus.OFFLINE && server.getStatus() != ServerStatus.MAINTENANCE) {
            serverDao.updateStatus(server.getId(), ServerStatus.OFFLINE);
            server.setStatus(ServerStatus.OFFLINE);
            eventBus.publish(new MetrixEvent.ServerUpdated(server.getId(), ServerStatus.OFFLINE));
        }
    }

    private boolean isLocalEndpoint(DockerEndpoint endpoint) {
        return endpoint.transportType() == DockerEndpoint.TransportType.UNIX_SOCKET
                || endpoint.transportType() == DockerEndpoint.TransportType.WINDOWS_NAMED_PIPE;
    }

    static Double readLinuxThermalZone(OperatingSystem os) {
        if (os != OperatingSystem.LINUX) {
            return null;
        }
        Path thermalPath = Path.of("/sys/class/thermal/thermal_zone0/temp");
        if (!Files.isReadable(thermalPath)) {
            return null;
        }
        try {
            String raw = Files.readString(thermalPath).trim();
            double milliCelsius = Double.parseDouble(raw);
            return milliCelsius > 200.0 ? milliCelsius / 1000.0 : milliCelsius;
        } catch (Exception e) {
            return null;
        }
    }

    private static Double sanitizeTemperature(Double temp) {
        if (temp == null || Double.isNaN(temp) || temp < -50.0 || temp > 150.0) {
            return null;
        }
        return round2(temp);
    }

    private static String cacheKey(Long serverId, String containerId) {
        return serverId + ":" + containerId;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}