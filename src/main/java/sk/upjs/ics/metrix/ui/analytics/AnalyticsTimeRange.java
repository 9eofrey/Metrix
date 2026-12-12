package sk.upjs.ics.metrix.ui.analytics;
import java.time.Duration;
public enum AnalyticsTimeRange {
    LAST_15M("analytics.range.15m", Duration.ofMinutes(15), "15 seconds", "HH:mm:ss"),
    LAST_1H("analytics.range.1h", Duration.ofHours(1), "1 minute", "HH:mm"),
    LAST_6H("analytics.range.6h", Duration.ofHours(6), "5 minutes", "HH:mm"),
    LAST_24H("analytics.range.24h", Duration.ofHours(24), "20 minutes", "dd.MM HH:mm");
    private final String i18nKey;
    private final Duration duration;
    private final String bucketInterval;
    private final String axisTimePattern;

    AnalyticsTimeRange(String i18nKey, Duration duration, String bucketInterval, String axisTimePattern) {
        this.i18nKey = i18nKey;
        this.duration = duration;
        this.bucketInterval = bucketInterval;
        this.axisTimePattern = axisTimePattern;
    }

    public String i18nKey() {
        return i18nKey;
    }

    public Duration duration() {
        return duration;
    }

    public String bucketInterval() {
        return bucketInterval;
    }

    public String axisTimePattern() {
        return axisTimePattern;
    }
}


