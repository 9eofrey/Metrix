package sk.upjs.ics.metrix.ui;

import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;

public enum NavSection {
    DASHBOARD("nav.dashboard", "dashboard.title", BootstrapIcons.SPEEDOMETER2),
    ANALYTICS("nav.analytics", "analytics.title", BootstrapIcons.GRAPH_UP),
    SERVERS("nav.servers", "servers.title", BootstrapIcons.SERVER),
    ALERTS("nav.alerts", "alerts.title", BootstrapIcons.BELL),
    SETTINGS("nav.settings", "settings.title", BootstrapIcons.GEAR);

    private final String navKey;
    private final String titleKey;
    private final BootstrapIcons icon;

    NavSection(String navKey, String titleKey, BootstrapIcons icon) {
        this.navKey = navKey;
        this.titleKey = titleKey;
        this.icon = icon;
    }

    public String navKey() {
        return navKey;
    }

    public String titleKey() {
        return titleKey;
    }

    public BootstrapIcons icon() {
        return icon;
    }
}