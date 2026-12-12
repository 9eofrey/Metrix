package sk.upjs.ics.metrix;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import sk.upjs.ics.metrix.docker.DefaultDockerTransport;
import sk.upjs.ics.metrix.docker.DockerEngineClient;
import sk.upjs.ics.metrix.docker.DockerMetricCollector;
import sk.upjs.ics.metrix.engine.HybridMetricCollector;
import sk.upjs.ics.metrix.engine.MetricCollector;
import sk.upjs.ics.metrix.locations.LocationDao;
import sk.upjs.ics.metrix.locations.PostgresLocationDao;
import sk.upjs.ics.metrix.tags.PostgresTagDao;
import sk.upjs.ics.metrix.tags.TagDao;
import sk.upjs.ics.metrix.servers.PostgresServerDao;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.containers.PostgresServiceContainerDao;
import sk.upjs.ics.metrix.containers.ServiceContainerDao;
import sk.upjs.ics.metrix.security.AuthDao;
import sk.upjs.ics.metrix.security.PostgresAuthDao;
import sk.upjs.ics.metrix.users.AppUserDao;
import sk.upjs.ics.metrix.users.PostgresAppUserDao;
import sk.upjs.ics.metrix.users.PostgresUserPreferencesDao;
import sk.upjs.ics.metrix.users.UserPreferencesDao;
import sk.upjs.ics.metrix.alerts.AlertRuleDao;
import sk.upjs.ics.metrix.alerts.PostgresAlertRuleDao;
import sk.upjs.ics.metrix.incidents.IncidentDao;
import sk.upjs.ics.metrix.incidents.PostgresIncidentDao;
import sk.upjs.ics.metrix.metrics.MetricLogDao;
import sk.upjs.ics.metrix.metrics.PostgresMetricLogDao;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.alerts.AlertEngine;
import sk.upjs.ics.metrix.engine.MetricScheduler;
import sk.upjs.ics.metrix.engine.MetricSimulator;
import sk.upjs.ics.metrix.security.LoginService;
import sk.upjs.ics.metrix.docker.OperatingSystem;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.rest.dao.RestAlertRuleDao;
import sk.upjs.ics.metrix.rest.dao.RestAppUserDao;
import sk.upjs.ics.metrix.rest.dao.RestAuthDao;
import sk.upjs.ics.metrix.rest.dao.RestIncidentDao;
import sk.upjs.ics.metrix.rest.dao.RestLocationDao;
import sk.upjs.ics.metrix.rest.dao.RestMetricLogDao;
import sk.upjs.ics.metrix.rest.dao.RestServerDao;
import sk.upjs.ics.metrix.rest.dao.RestServiceContainerDao;
import sk.upjs.ics.metrix.rest.dao.RestTagDao;
import sk.upjs.ics.metrix.rest.dao.RestUserPreferencesDao;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.Set;

public enum Factory {
    INSTANCE;

    private static final Logger log = LoggerFactory.getLogger(Factory.class);

    private final Object lock = new Object();

    private volatile HikariDataSource dataSource;
    private volatile JdbcOperations jdbcOperations;
    private volatile LocationDao locationDao;
    private volatile TagDao tagDao;
    private volatile ServerDao serverDao;
    private volatile ServiceContainerDao serviceContainerDao;
    private volatile AppUserDao appUserDao;
    private volatile UserPreferencesDao userPreferencesDao;
    private volatile AuthDao authDao;
    private volatile AlertRuleDao alertRuleDao;
    private volatile IncidentDao incidentDao;
    private volatile MetricLogDao metricLogDao;
    private volatile EventBus eventBus;
    private volatile AlertEngine alertEngine;
    private volatile MetricSimulator metricSimulator;
    private volatile MetricScheduler metricScheduler;
    private volatile LoginService loginService;
    private volatile DockerEngineClient dockerEngineClient;
    private volatile MetricCollector metricCollector;
    private volatile RestClient restClient;

    public DataSource getDataSource() {
        if (dataSource == null) {
            synchronized (lock) {
                if (dataSource == null) {
                    dataSource = createDataSource();
                }
            }
        }
        return dataSource;
    }

    public JdbcOperations getJdbcOperations() {
        if (jdbcOperations == null) {
            synchronized (lock) {
                if (jdbcOperations == null) {
                    jdbcOperations = new JdbcTemplate(getDataSource());
                }
            }
        }
        return jdbcOperations;
    }

    public LocationDao getLocationDao() {
        if (locationDao == null) {
            synchronized (lock) {
                if (locationDao == null) {
                    locationDao = isRestMode()
                            ? new RestLocationDao(getRestClient())
                            : new PostgresLocationDao(getJdbcOperations());
                }
            }
        }
        return locationDao;
    }

    public TagDao getTagDao() {
        if (tagDao == null) {
            synchronized (lock) {
                if (tagDao == null) {
                    tagDao = isRestMode()
                            ? new RestTagDao(getRestClient())
                            : new PostgresTagDao(getJdbcOperations());
                }
            }
        }
        return tagDao;
    }

    public ServerDao getServerDao() {
        if (serverDao == null) {
            synchronized (lock) {
                if (serverDao == null) {
                    serverDao = isRestMode()
                            ? new RestServerDao(getRestClient())
                            : new PostgresServerDao(getJdbcOperations());
                }
            }
        }
        return serverDao;
    }

    public ServiceContainerDao getServiceContainerDao() {
        if (serviceContainerDao == null) {
            synchronized (lock) {
                if (serviceContainerDao == null) {
                    serviceContainerDao = isRestMode()
                            ? new RestServiceContainerDao(getRestClient())
                            : new PostgresServiceContainerDao(getJdbcOperations());
                }
            }
        }
        return serviceContainerDao;
    }

    public AppUserDao getAppUserDao() {
        if (appUserDao == null) {
            synchronized (lock) {
                if (appUserDao == null) {
                    appUserDao = isRestMode()
                            ? new RestAppUserDao(getRestClient())
                            : new PostgresAppUserDao(getJdbcOperations());
                }
            }
        }
        return appUserDao;
    }

    public UserPreferencesDao getUserPreferencesDao() {
        if (userPreferencesDao == null) {
            synchronized (lock) {
                if (userPreferencesDao == null) {
                    userPreferencesDao = isRestMode()
                            ? new RestUserPreferencesDao(getRestClient())
                            : new PostgresUserPreferencesDao(getJdbcOperations());
                }
            }
        }
        return userPreferencesDao;
    }

    public AuthDao getAuthDao() {
        if (authDao == null) {
            synchronized (lock) {
                if (authDao == null) {
                    authDao = isRestMode()
                            ? new RestAuthDao(getRestClient())
                            : new PostgresAuthDao(getJdbcOperations());
                }
            }
        }
        return authDao;
    }

    public AlertRuleDao getAlertRuleDao() {
        if (alertRuleDao == null) {
            synchronized (lock) {
                if (alertRuleDao == null) {
                    alertRuleDao = isRestMode()
                            ? new RestAlertRuleDao(getRestClient())
                            : new PostgresAlertRuleDao(getJdbcOperations());
                }
            }
        }
        return alertRuleDao;
    }

    public IncidentDao getIncidentDao() {
        if (incidentDao == null) {
            synchronized (lock) {
                if (incidentDao == null) {
                    incidentDao = isRestMode()
                            ? new RestIncidentDao(getRestClient())
                            : new PostgresIncidentDao(getJdbcOperations());
                }
            }
        }
        return incidentDao;
    }

    public MetricLogDao getMetricLogDao() {
        if (metricLogDao == null) {
            synchronized (lock) {
                if (metricLogDao == null) {
                    metricLogDao = isRestMode()
                            ? new RestMetricLogDao(getRestClient())
                            : new PostgresMetricLogDao(getJdbcOperations());
                }
            }
        }
        return metricLogDao;
    }

    public EventBus getEventBus() {
        if (eventBus == null) {
            synchronized (lock) {
                if (eventBus == null) {
                    eventBus = new EventBus();
                }
            }
        }
        return eventBus;
    }

    public AlertEngine getAlertEngine() {
        if (alertEngine == null) {
            synchronized (lock) {
                if (alertEngine == null) {
                    alertEngine = new AlertEngine(
                            getAlertRuleDao(),
                            getIncidentDao(),
                            getServerDao(),
                            getEventBus()
                    );
                }
            }
        }
        return alertEngine;
    }

    public MetricSimulator getMetricSimulator() {
        if (metricSimulator == null) {
            synchronized (lock) {
                if (metricSimulator == null) {
                    metricSimulator = new MetricSimulator();
                }
            }
        }
        return metricSimulator;
    }

    public MetricScheduler getMetricScheduler() {
        if (metricScheduler == null) {
            synchronized (lock) {
                if (metricScheduler == null) {
                    metricScheduler = new MetricScheduler(
                            getServerDao(),
                            getMetricLogDao(),
                            getAlertEngine(),
                            getMetricCollector(),
                            getEventBus()
                    );
                }
            }
        }
        return metricScheduler;
    }
    public LoginService getLoginService() {
        if (loginService == null) {
            synchronized (lock) {
                if (loginService == null) {
                    loginService = new LoginService(getAuthDao(), getUserPreferencesDao());
                }
            }
        }
        return loginService;
    }
    public DockerEngineClient getDockerEngineClient() {
        if (dockerEngineClient == null) {
            synchronized (lock) {
                if (dockerEngineClient == null) {
                    int timeoutMs = AppConfig.getInt("DOCKER_TIMEOUT_MS", "docker.timeoutMs", 3000);
                    dockerEngineClient = new DockerEngineClient(
                            new DefaultDockerTransport(),
                            Duration.ofMillis(timeoutMs)
                    );
                }
            }
        }
        return dockerEngineClient;
    }

    public MetricCollector getMetricCollector() {
        if (metricCollector == null) {
            synchronized (lock) {
                if (metricCollector == null) {
                    String mode = AppConfig.get("METRICS_MODE", "metrics.mode", "HYBRID").trim();
                    if ("SIMULATOR".equalsIgnoreCase(mode)) {
                        log.info("Initializing MetricCollector in SIMULATOR mode");
                        metricCollector = getMetricSimulator();
                    } else {
                        String configuredHost = AppConfig.get("DOCKER_HOST", "docker.host", "");
                        int tcpPort = AppConfig.getInt("DOCKER_TCP_PORT", "docker.tcp.port", 2375);
                        boolean syncContainers = AppConfig.getBoolean("DOCKER_SYNC_CONTAINERS", "docker.syncContainers", true);
                        String rawLocalIps = AppConfig.get("DOCKER_LOCAL_SERVER_IPS", "docker.localServerIps", "127.0.0.1,::1,localhost");
                        Set<String> localIps = DockerMetricCollector.parseLocalIpSet(rawLocalIps);

                        var dockerCollector = new DockerMetricCollector(
                                getDockerEngineClient(),
                                getServerDao(),
                                getServiceContainerDao(),
                                getEventBus(),
                                OperatingSystem.detect(),
                                configuredHost,
                                localIps,
                                tcpPort,
                                syncContainers
                        );

                        if ("DOCKER".equalsIgnoreCase(mode)) {
                            log.info("Initializing MetricCollector in DOCKER mode (os={}, tcpPort={}, syncContainers={})",
                                    OperatingSystem.detect(), tcpPort, syncContainers);
                            metricCollector = dockerCollector;
                        } else {
                            log.info("Initializing MetricCollector in HYBRID mode (os={}, localIps={}, syncContainers={})",
                                    OperatingSystem.detect(), localIps, syncContainers);
                            metricCollector = new HybridMetricCollector(dockerCollector, getMetricSimulator(), localIps);
                        }
                    }
                }
            }
        }
        return metricCollector;
    }



    public void shutdown() {
        synchronized (lock) {
            if (metricScheduler != null) {
                metricScheduler.stop();
                metricScheduler = null;
            }
            if (metricCollector != null) {
                metricCollector.reset();
                metricCollector = null;
            }
            dockerEngineClient = null;
            if (metricSimulator != null) {
                metricSimulator.reset();
                metricSimulator = null;
            }
            if (dataSource != null && !dataSource.isClosed()) {
                log.info("Closing HikariCP connection pool");
                dataSource.close();
            }
            if (eventBus != null) {
                eventBus.clear();
                eventBus = null;
            }
            if (alertEngine != null) {
                alertEngine.clearState();
                alertEngine = null;
            }
            dataSource = null;
            jdbcOperations = null;
            locationDao = null;
            tagDao = null;
            serverDao = null;
            serviceContainerDao = null;
            appUserDao = null;
            userPreferencesDao = null;
            authDao = null;
            alertRuleDao = null;
            incidentDao = null;
            metricLogDao = null;
            loginService = null;
            restClient = null;
        }
    }

    static String ensureStringTypeUnspecified(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalStateException("Database JDBC URL cannot be null or blank");
        }
        if (rawUrl.contains("stringtype=")) {
            return rawUrl;
        }
        String separator = rawUrl.contains("?") ? "&" : "?";
        return rawUrl + separator + "stringtype=unspecified";
    }

    private HikariDataSource createDataSource() {
        String rawUrl = AppConfig.get("DB_JDBC", "db.url", "jdbc:postgresql://localhost:5432/metrix");
        String jdbcUrl = ensureStringTypeUnspecified(rawUrl);
        String user = AppConfig.get("DB_USER", "db.user", "metrix");
        String password = AppConfig.get("DB_PASSWORD", "db.password", "metrix");
        int maxPoolSize = AppConfig.getInt("DB_POOL_MAX_SIZE", "db.pool.maxSize", 10);
        int minIdle = AppConfig.getInt("DB_POOL_MIN_IDLE", "db.pool.minIdle", 2);
        int connectionTimeoutMs = AppConfig.getInt("DB_POOL_TIMEOUT_MS", "db.pool.connectionTimeoutMs", 5000);

        log.info("Initializing HikariCP pool (maxSize={}, minIdle={})", maxPoolSize, minIdle);

        var config = new HikariConfig();
        config.setPoolName("metrix-hikari-pool");
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(maxPoolSize);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(connectionTimeoutMs);

        return new HikariDataSource(config);
    }

    public boolean isRestMode() {
        return "REST".equalsIgnoreCase(AppConfig.get("DAO_MODE", "dao.mode", "JDBC").trim());
    }

    public RestClient getRestClient() {
        if (restClient == null) {
            synchronized (lock) {
                if (restClient == null) {
                    String baseUrl = AppConfig.get("API_BASE_URL", "api.baseUrl", "http://localhost:8080");
                    int timeoutMs = AppConfig.getInt("API_TIMEOUT_MS", "api.timeoutMs", 10000);
                    log.info("Initializing RestClient (baseUrl={}, timeoutMs={})", baseUrl, timeoutMs);
                    restClient = new RestClient(baseUrl, Duration.ofMillis(timeoutMs));
                }
            }
        }
        return restClient;
    }
}