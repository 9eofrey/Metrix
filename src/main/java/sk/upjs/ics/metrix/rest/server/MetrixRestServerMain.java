package sk.upjs.ics.metrix.rest.server;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.AppConfig;
import sk.upjs.ics.metrix.Factory;

public class MetrixRestServerMain {

    private static final Logger log = LoggerFactory.getLogger(MetrixRestServerMain.class);

    public static void main(String[] args) {
        System.setProperty("DAO_MODE", "JDBC");

        int port = AppConfig.getInt("API_PORT", "api.port", 8080);

        var server = new MetrixRestServer(
                Factory.INSTANCE.getLocationDao(),
                Factory.INSTANCE.getTagDao(),
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getServiceContainerDao(),
                Factory.INSTANCE.getAppUserDao(),
                Factory.INSTANCE.getUserPreferencesDao(),
                Factory.INSTANCE.getAuthDao(),
                Factory.INSTANCE.getAlertRuleDao(),
                Factory.INSTANCE.getIncidentDao(),
                Factory.INSTANCE.getMetricLogDao()
        );

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down MetriX REST API server...");
            server.stop();
            Factory.INSTANCE.shutdown();
        }, "metrix-rest-shutdown"));

        server.start(port);
    }
}
