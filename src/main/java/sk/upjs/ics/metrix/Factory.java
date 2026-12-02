package sk.upjs.ics.metrix;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

public enum Factory {
    INSTANCE;

    private static final Logger log = LoggerFactory.getLogger(Factory.class);

    private final Object lock = new Object();

    private volatile HikariDataSource dataSource;
    private volatile JdbcOperations jdbcOperations;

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

    /**
     * Коректне закриття пулу з'єднань (викликається при виході з програми або при скиданні в тестах).
     */
    public void shutdown() {
        synchronized (lock) {
            if (dataSource != null && !dataSource.isClosed()) {
                log.info("Closing HikariCP connection pool");
                dataSource.close();
            }
            dataSource = null;
            jdbcOperations = null;
        }
    }

    /**
     * Допоміжний метод: гарантує наявність параметра stringtype=unspecified у JDBC URL,
     * щоб драйвер PostgreSQL коректно приймав Java String у колонки типу ENUM.
     */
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
}