package sk.upjs.ics.metrix.ui;

import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.users.AppLanguage;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class MainLayoutTest {

    @AfterEach
    void resetLanguage() {
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);
    }

    @Test
    void mainLayoutFxmlExistsOnClasspath() {
        assertThat(MainLayoutTest.class.getResource("/fxml/MainLayoutView.fxml")).isNotNull();
    }

    @Test
    void allNavSectionsHaveValidTranslationsAcrossAllLanguagesAndIcons() {
        for (AppLanguage lang : AppLanguage.values()) {
            I18nManager.INSTANCE.setLanguage(lang);
            for (NavSection section : NavSection.values()) {
                assertThat(section.icon()).isNotNull();
                assertThat(I18nManager.INSTANCE.get(section.navKey()))
                        .as("navKey %s for %s", section.navKey(), lang)
                        .doesNotStartWith("!")
                        .isNotBlank();
                assertThat(I18nManager.INSTANCE.get(section.titleKey()))
                        .as("titleKey %s for %s", section.titleKey(), lang)
                        .doesNotStartWith("!")
                        .isNotBlank();
            }
        }
    }

    @Test
    void statusBarParameterizedTranslationsFormatCorrectly() {
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);
        assertThat(I18nManager.INSTANCE.get("status.polling", 2)).isEqualTo("Polling: 2s");
        assertThat(I18nManager.INSTANCE.get("status.incidents.open", 5)).isEqualTo("Open incidents: 5");

        I18nManager.INSTANCE.setLanguage(AppLanguage.UA);
        assertThat(I18nManager.INSTANCE.get("status.polling", 5)).isEqualTo("Опитування: 5с");
        assertThat(I18nManager.INSTANCE.get("status.incidents.open", 3)).isEqualTo("Відкриті інциденти: 3");
    }

    @Test
    void loadedViewDisposeSafelyInvokesControllerAndHandlesNull() {
        var disposed = new AtomicBoolean(false);
        var withController = new LoadedView(new StackPane(), () -> disposed.set(true));
        withController.disposeSafely();
        assertThat(disposed.get()).isTrue();

        var withoutController = LoadedView.of(new StackPane());
        assertThatCode(withoutController::disposeSafely).doesNotThrowAnyException();
    }
}