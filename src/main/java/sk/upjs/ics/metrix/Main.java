package sk.upjs.ics.metrix;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.security.LoginResult;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.ui.login.LoginController;
import sk.upjs.ics.metrix.ui.main.MainLayoutController;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;

import java.io.IOException;
import java.net.URL;

public class Main extends Application {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Stage primaryStage;
    private DisposableController activeRootController;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        log.info("Starting MetriX application");

        ThemeManager.INSTANCE.applyTheme(ThemeMode.DARK);
        I18nManager.INSTANCE.setLanguage(AppLanguage.EN);

        stage.titleProperty().bind(I18nManager.INSTANCE.bind("app.title"));
        stage.setMinWidth(980);
        stage.setMinHeight(640);

        showLoginView();
        stage.show();
    }

    public void showLoginView() {
        disposeActiveRootController();

        URL fxmlUrl = requireResource("/fxml/LoginView.fxml");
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

        showMainLayout(result);
    }

    private void showMainLayout(LoginResult result) {
        disposeActiveRootController();

        URL fxmlUrl = requireResource("/fxml/MainLayoutView.fxml");
        var controller = new MainLayoutController(
                result.principal(),
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getEventBus(),
                result.preferences().getPollIntervalSec(),
                this::handleLogout,
                null
        );

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            Parent root = loader.load();
            activeRootController = controller;
            setSceneRoot(root);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load MainLayoutView.fxml", e);
        }
    }

    private void handleLogout() {
        disposeActiveRootController();
        Factory.INSTANCE.getMetricScheduler().stop();
        Factory.INSTANCE.getLoginService().logout();
        showLoginView();
    }

    private void disposeActiveRootController() {
        if (activeRootController != null) {
            activeRootController.dispose();
            activeRootController = null;
        }
    }

    private void setSceneRoot(Parent root) {
        if (primaryStage.getScene() == null) {
            var scene = new Scene(root, 1240, 760);
            ThemeManager.INSTANCE.attachCustomCss(scene);
            primaryStage.setScene(scene);
        } else {
            primaryStage.getScene().setRoot(root);
        }
    }

    private URL requireResource(String path) {
        URL url = Main.class.getResource(path);
        if (url == null) {
            throw new IllegalStateException("Resource " + path + " not found");
        }
        return url;
    }

    @Override
    public void stop() {
        log.info("Shutting down MetriX application");
        disposeActiveRootController();
        Factory.INSTANCE.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }
}