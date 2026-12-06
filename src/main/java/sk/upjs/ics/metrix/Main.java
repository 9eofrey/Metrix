package sk.upjs.ics.metrix;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.security.LoginResult;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.ui.login.LoginController;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;

import java.io.IOException;
import java.net.URL;

public class Main extends Application {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Stage primaryStage;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        log.info("Starting MetriX application");

        ThemeManager.INSTANCE.applyTheme(ThemeMode.DARK);
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);

        stage.titleProperty().bind(I18nManager.INSTANCE.bind("app.title"));
        stage.setMinWidth(860);
        stage.setMinHeight(560);

        showLoginView();
        stage.show();
    }

    public void showLoginView() {
        URL fxmlUrl = Main.class.getResource("/fxml/LoginView.fxml");
        if (fxmlUrl == null) {
            throw new IllegalStateException("Resource /fxml/LoginView.fxml not found");
        }

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(new LoginController(Factory.INSTANCE.getLoginService(), this::onLoginSuccess));

        try {
            Parent root = loader.load();
            setSceneRoot(root);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load LoginView.fxml", e);
        }
    }

    private void onLoginSuccess(LoginResult result) {
        var prefs = result.preferences();
        ThemeManager.INSTANCE.applyTheme(prefs.getTheme());
        I18nManager.INSTANCE.setLanguage(prefs.getLanguage());
        Factory.INSTANCE.getMetricScheduler().start(prefs.getPollIntervalSec());

        // Тимчасова заглушка до Коміту #22 (MainLayoutView із боковим меню)
        showAuthenticatedPlaceholder(result);
    }

    private void showAuthenticatedPlaceholder(LoginResult result) {
        var principal = result.principal();
        var prefs = result.preferences();

        var welcomeLabel = new Label("Signed in as: " + principal.username() + " (" + principal.role() + ")");
        welcomeLabel.getStyleClass().add("title-2");

        var detailsLabel = new Label(String.format(
                "Theme: %s | Language: %s | Polling: every %ds (Scheduler running: %s)",
                prefs.getTheme(),
                prefs.getLanguage(),
                prefs.getPollIntervalSec(),
                Factory.INSTANCE.getMetricScheduler().isRunning()
        ));
        detailsLabel.getStyleClass().add("text-muted");

        var logoutButton = new Button();
        logoutButton.textProperty().bind(I18nManager.INSTANCE.bind("nav.logout"));
        logoutButton.setGraphic(new FontIcon(BootstrapIcons.BOX_ARROW_LEFT));
        logoutButton.setOnAction(e -> handleLogout());

        var root = new VBox(14, welcomeLabel, detailsLabel, logoutButton);
        root.setAlignment(Pos.CENTER);
        setSceneRoot(root);
    }

    private void handleLogout() {
        Factory.INSTANCE.getMetricScheduler().stop();
        Factory.INSTANCE.getLoginService().logout();
        showLoginView();
    }

    private void setSceneRoot(Parent root) {
        if (primaryStage.getScene() == null) {
            var scene = new Scene(root, 1080, 680);
            ThemeManager.INSTANCE.attachCustomCss(scene);
            primaryStage.setScene(scene);
        } else {
            primaryStage.getScene().setRoot(root);
        }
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