package sk.upjs.ics.metrix;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcOperations;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

public abstract class AbstractTimescaleContainerTest {

    private static final DockerImageName TIMESCALE_IMAGE = DockerImageName
            .parse("timescale/timescaledb:latest-pg15")
            .asCompatibleSubstituteFor("postgres");

    protected static final PostgreSQLContainer<?> TIMESCALE;

    static {
        TIMESCALE = new PostgreSQLContainer<>(TIMESCALE_IMAGE)
                .withDatabaseName("metrix_test")
                .withUsername("metrix_test")
                .withPassword("metrix_test")
                .withCopyFileToContainer(
                        MountableFile.forHostPath("./docker/init/01_schema.sql"),
                        "/docker-entrypoint-initdb.d/01_schema.sql"
                );
        TIMESCALE.start();

        System.setProperty("DAO_MODE", "JDBC");
        System.setProperty("DB_JDBC", TIMESCALE.getJdbcUrl());
        System.setProperty("DB_USER", TIMESCALE.getUsername());
        System.setProperty("DB_PASSWORD", TIMESCALE.getPassword());
        Factory.INSTANCE.shutdown();
    }

    protected JdbcOperations jdbc() {
        return Factory.INSTANCE.getJdbcOperations();
    }

    protected void clearTables() {
        var jdbc = jdbc();
        jdbc.update("DELETE FROM metric_logs");
        jdbc.update("""
                TRUNCATE TABLE
                    incidents,
                    alert_rules,
                    service_containers,
                    user_server_access,
                    server_tags,
                    tags,
                    servers,
                    locations,
                    user_preferences,
                    app_users
                RESTART IDENTITY CASCADE
                """);
    }

    @BeforeEach
    void resetDatabaseState() {
        clearTables();
    }
}