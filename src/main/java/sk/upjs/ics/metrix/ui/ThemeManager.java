package sk.upjs.ics.metrix.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.users.ThemeMode;

import java.net.URL;

public enum ThemeManager {
    INSTANCE;

    private static final Logger log = LoggerFactory.getLogger(ThemeManager.class);
    private static final String CUSTOM_CSS_PATH = "/css/styles.css";

    private final ObjectProperty<ThemeMode> theme = new SimpleObjectProperty<>(ThemeMode.DARK);

    public ThemeMode getTheme() {
        return theme.get();
    }

    public ReadOnlyObjectProperty<ThemeMode> themeProperty() {
        return theme;
    }

    public void applyTheme(ThemeMode mode) {
        ThemeMode target = (mode != null) ? mode : ThemeMode.DARK;
        Application.setUserAgentStylesheet(stylesheetFor(target));
        theme.set(target);
        log.atInfo().addKeyValue("theme", target.name()).log("Application theme applied");
    }

    public void attachCustomCss(Scene scene) {
        if (scene == null) {
            return;
        }
        URL cssUrl = ThemeManager.class.getResource(CUSTOM_CSS_PATH);
        if (cssUrl == null) {
            log.warn("Custom stylesheet {} not found", CUSTOM_CSS_PATH);
            return;
        }
        String externalForm = cssUrl.toExternalForm();
        if (!scene.getStylesheets().contains(externalForm)) {
            scene.getStylesheets().add(externalForm);
        }
    }

    static String stylesheetFor(ThemeMode mode) {
        return (mode == ThemeMode.LIGHT)
                ? new PrimerLight().getUserAgentStylesheet()
                : new PrimerDark().getUserAgentStylesheet();
    }
}