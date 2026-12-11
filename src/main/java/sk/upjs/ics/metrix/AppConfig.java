package sk.upjs.ics.metrix;

import java.io.IOException;
import java.util.Properties;

public final class AppConfig {

    private static final Properties PROPERTIES = new Properties();

    static {
        try (var stream = AppConfig.class.getResourceAsStream("/application.properties")) {
            if (stream != null) {
                PROPERTIES.load(stream);
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError("Failed to load application.properties: " + e.getMessage());
        }
    }

    private AppConfig() {
    }

    public static String get(String systemKey, String propKey, String defaultValue) {
        var sysVal = System.getProperty(systemKey);
        if (sysVal != null && !sysVal.isBlank()) {
            return sysVal;
        }
        var envVal = System.getenv(systemKey);
        if (envVal != null && !envVal.isBlank()) {
            return envVal;
        }
        return PROPERTIES.getProperty(propKey, defaultValue);
    }

    public static int getInt(String systemKey, String propKey, int defaultValue) {
        var raw = get(systemKey, propKey, String.valueOf(defaultValue));
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
    public static boolean getBoolean(String systemKey, String propKey, boolean defaultValue) {
        var raw = get(systemKey, propKey, String.valueOf(defaultValue));
        String normalized = raw.trim().toLowerCase();
        if ("true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized) || "0".equals(normalized) || "no".equals(normalized)) {
            return false;
        }
        return defaultValue;
    }
}