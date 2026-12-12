package sk.upjs.ics.metrix.ui;

import javafx.beans.binding.StringBinding;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;
import java.util.Locale;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class I18nManagerTest {

    @AfterEach
    void resetLanguage() {
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);
    }

    @Test
    void allThreeLanguageBundlesContainExactSameKeysAndNonBlankValues() {
        var en = I18nManager.loadBundle(AppLanguage.EN);
        var sk = I18nManager.loadBundle(AppLanguage.SK);
        var ua = I18nManager.loadBundle(AppLanguage.UA);

        Set<String> enKeys = en.keySet();
        assertThat(enKeys).isNotEmpty();
        assertThat(sk.keySet()).containsExactlyInAnyOrderElementsOf(enKeys);
        assertThat(ua.keySet()).containsExactlyInAnyOrderElementsOf(enKeys);

        for (String key : enKeys) {
            assertThat(en.getString(key)).as("EN key: " + key).isNotBlank();
            assertThat(sk.getString(key)).as("SK key: " + key).isNotBlank();
            assertThat(ua.getString(key)).as("UA key: " + key).isNotBlank();
        }
    }

    @Test
    void stringBindingUpdatesReactivelyWhenLanguageChanges() {
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);
        StringBinding navBinding = I18nManager.INSTANCE.bind("nav.dashboard");

        assertThat(navBinding.get()).isEqualTo("Dashboard");

        I18nManager.INSTANCE.setLanguage(AppLanguage.SK);
        assertThat(navBinding.get()).isEqualTo("Prehľad");

        I18nManager.INSTANCE.setLanguage(AppLanguage.UA);
        assertThat(navBinding.get()).isEqualTo("Огляд");
    }

    @Test
    void missingKeyReturnsDiagnosticPlaceholderInsteadOfThrowing() {
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);
        assertThat(I18nManager.INSTANCE.get("non.existent.key")).isEqualTo("!non.existent.key!");
        assertThat(I18nManager.INSTANCE.get("   ")).isEmpty();
    }

    @Test
    void themeManagerResolvesDistinctAtlantaFxStylesheetsAndCustomCssExists() {
        String light = ThemeManager.stylesheetFor(ThemeMode.LIGHT);
        String dark = ThemeManager.stylesheetFor(ThemeMode.DARK);

        assertThat(light).isNotBlank().contains("primer-light");
        assertThat(dark).isNotBlank().contains("primer-dark");
        assertThat(light).isNotEqualTo(dark);
        assertThat(ThemeManager.class.getResource("/css/styles.css")).isNotNull();
    }

    @Test
    void resolvesSystemLanguageWithEnglishFallback() {
        assertThat(I18nManager.resolveSystemLanguage(Locale.of("sk", "SK"))).isEqualTo(AppLanguage.SK);
        assertThat(I18nManager.resolveSystemLanguage(Locale.of("uk", "UA"))).isEqualTo(AppLanguage.UA);
        assertThat(I18nManager.resolveSystemLanguage(Locale.GERMAN)).isEqualTo(AppLanguage.EN);
        assertThat(I18nManager.resolveSystemLanguage(Locale.FRENCH)).isEqualTo(AppLanguage.EN);
        assertThat(I18nManager.resolveSystemLanguage(null)).isEqualTo(AppLanguage.EN);
    }
}