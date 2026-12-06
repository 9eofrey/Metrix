package sk.upjs.ics.metrix;

import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;

public class Main extends Application {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    @Override
    public void start(Stage stage) {
        log.info("Starting MetriX application");
        ThemeManager.INSTANCE.applyTheme(ThemeMode.DARK);
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);

        var title = new Label();
        title.textProperty().bind(I18nManager.INSTANCE.bind("app.title"));
        title.getStyleClass().add("title-2");

        var subtitle = new Label();
        subtitle.textProperty().bind(I18nManager.INSTANCE.bind("login.subtitle"));
        subtitle.getStyleClass().add("text-muted");

        var root = new VBox(12, title, subtitle);
        root.setAlignment(Pos.CENTER);

        var scene = new Scene(root, 960, 600);
        ThemeManager.INSTANCE.attachCustomCss(scene);

        stage.titleProperty().bind(I18nManager.INSTANCE.bind("app.title"));
        stage.setMinWidth(800);
        stage.setMinHeight(520);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        log.info("Shutting down MetriX application");
        Factory.INSTANCE.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }
}