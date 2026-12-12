package sk.upjs.ics.metrix.ui;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.StringBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.users.AppLanguage;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

public enum I18nManager {
    INSTANCE;

    private static final Logger log = LoggerFactory.getLogger(I18nManager.class);
    private static final ResourceBundle.Control NO_FALLBACK_CONTROL =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private final ObjectProperty<AppLanguage> language = new SimpleObjectProperty<>(AppLanguage.EN);
    private volatile ResourceBundle currentBundle = loadBundle(AppLanguage.EN);

    public AppLanguage getLanguage() {
        return language.get();
    }

    public ReadOnlyObjectProperty<AppLanguage> languageProperty() {
        return language;
    }

    public void setLanguage(AppLanguage newLanguage) {
        AppLanguage target = (newLanguage != null) ? newLanguage : AppLanguage.EN;
        if (target == language.get() && currentBundle != null) {
            return;
        }
        currentBundle = loadBundle(target);
        language.set(target);
        log.atInfo().addKeyValue("language", target.name()).log("Application language changed");
    }

    public static AppLanguage resolveSystemLanguage() {
        String lang = Locale.getDefault().getLanguage().toLowerCase(Locale.ROOT);
        return switch (lang) {
            case "sk" -> AppLanguage.SK;
            case "uk", "ua" -> AppLanguage.UA;
            default -> AppLanguage.EN;
        };
    }

    public String get(String key, Object... args) {
        if (key == null || key.isBlank()) {
            return "";
        }
        try {
            String pattern = currentBundle.getString(key);
            return (args == null || args.length == 0) ? pattern : MessageFormat.format(pattern, args);
        } catch (MissingResourceException e) {
            log.atWarn().addKeyValue("missingKey", key).addKeyValue("language", getLanguage().name())
                    .log("Missing translation key");
            return "!" + key + "!";
        }
    }

    public StringBinding bind(String key, Object... args) {
        return Bindings.createStringBinding(() -> get(key, args), language);
    }

    static ResourceBundle loadBundle(AppLanguage lang) {
        Locale locale = Locale.of(lang.name().toLowerCase(Locale.ROOT));

        ResourceBundle.Control control =
                ResourceBundle.Control.getNoFallbackControl(
                        ResourceBundle.Control.FORMAT_PROPERTIES
                );

        return ResourceBundle.getBundle(
                "i18n.messages",
                locale,
                control
        );
    }
}