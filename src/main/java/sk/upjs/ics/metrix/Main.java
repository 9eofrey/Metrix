package sk.upjs.ics.metrix;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.security.LoginResult;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.LoadedView;
import sk.upjs.ics.metrix.ui.NavSection;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.ui.dashboard.DashboardController;
import sk.upjs.ics.metrix.ui.dashboard.DashboardService;
import sk.upjs.ics.metrix.ui.login.LoginController;
import sk.upjs.ics.metrix.ui.main.MainLayoutController;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.ui.analytics.AnalyticsController;
import sk.upjs.ics.metrix.ui.analytics.AnalyticsService;
import sk.upjs.ics.metrix.ui.servers.ServersController;
import sk.upjs.ics.metrix.ui.servers.ServersService;
import sk.upjs.ics.metrix.ui.alerts.AlertsController;
import sk.upjs.ics.metrix.ui.alerts.AlertsService;
import sk.upjs.ics.metrix.ui.settings.SettingsController;
import sk.upjs.ics.metrix.ui.settings.SettingsService;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;

public class Main extends Application {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Stage primaryStage;
    private DisposableController activeRootController;
    private MainLayoutController mainLayoutController;
    private Long selectedAnalyticsServerId;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        log.info("Starting MetriX application");

        ThemeManager.INSTANCE.applyTheme(resolveSystemTheme());
        I18nManager.INSTANCE.setLanguage(I18nManager.resolveSystemLanguage());

        stage.titleProperty().bind(I18nManager.INSTANCE.bind("app.title"));
        stage.setMinWidth(980);
        stage.setMinHeight(640);

        showLoginView();
        stage.show();
    }

    private static ThemeMode resolveSystemTheme() {
        String gtkTheme = System.getenv("GTK_THEME");
        if (gtkTheme != null && gtkTheme.toLowerCase(Locale.ROOT).contains("dark")) {
            return ThemeMode.DARK;
        }

        String colorFgBg = System.getenv("COLORFGBG");
        if (colorFgBg != null && colorFgBg.endsWith(";0")) {
            return ThemeMode.DARK;
        }

        return ThemeMode.LIGHT;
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
        Principal principal = result.principal();

        var controller = new MainLayoutController(
                principal,
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getEventBus(),
                result.preferences().getPollIntervalSec(),
                this::handleLogout,
                section -> loadSectionView(section, principal)
        );
        this.mainLayoutController = controller;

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

    private LoadedView loadSectionView(NavSection section, Principal principal) {
        return switch (section) {
            case DASHBOARD -> loadDashboardView(principal);
            case ANALYTICS -> loadAnalyticsView(principal);
            case SERVERS -> loadServersView(principal);
            case ALERTS -> loadAlertsView(principal);
            case SETTINGS -> loadSettingsView(principal);
        };
    }

    private LoadedView loadServersView(Principal principal) {
        URL fxmlUrl = requireResource("/fxml/ServersView.fxml");
        var service = new ServersService(
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getServiceContainerDao(),
                Factory.INSTANCE.getLocationDao(),
                Factory.INSTANCE.getTagDao(),
                Factory.INSTANCE.getEventBus()
        );
        var controller = new ServersController(
                principal,
                service,
                Factory.INSTANCE.getEventBus()
        );

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            return new LoadedView(loader.load(), controller);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load ServersView.fxml", e);
        }
    }
    private LoadedView loadAlertsView(Principal principal) {
        URL fxmlUrl = requireResource("/fxml/AlertsView.fxml");
        var service = new AlertsService(
                Factory.INSTANCE.getAlertRuleDao(),
                Factory.INSTANCE.getIncidentDao(),
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getEventBus()
        );
        var controller = new AlertsController(
                principal,
                service,
                Factory.INSTANCE.getEventBus()
        );

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            return new LoadedView(loader.load(), controller);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AlertsView.fxml", e);
        }
    }

    private LoadedView loadSettingsView(Principal principal) {
        URL fxmlUrl = requireResource("/fxml/SettingsView.fxml");
        var service = new SettingsService(
                Factory.INSTANCE.getUserPreferencesDao(),
                Factory.INSTANCE.getAuthDao(),
                Factory.INSTANCE.getAppUserDao(),
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getEventBus()
        );
        var controller = new SettingsController(principal, service);

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            return new LoadedView(loader.load(), controller);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load SettingsView.fxml", e);
        }
    }

    private LoadedView loadDashboardView(Principal principal) {
        URL fxmlUrl = requireResource("/fxml/DashboardView.fxml");
        var service = new DashboardService(
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getMetricLogDao(),
                Factory.INSTANCE.getIncidentDao(),
                Factory.INSTANCE.getTagDao()
        );
        var controller = new DashboardController(
                principal,
                service,
                Factory.INSTANCE.getEventBus(),
                serverId -> {
                    this.selectedAnalyticsServerId = serverId;
                    if (mainLayoutController != null) {
                        mainLayoutController.navigateTo(NavSection.ANALYTICS);
                    }
                },
                () -> {
                    if (mainLayoutController != null) {
                        mainLayoutController.navigateTo(NavSection.ALERTS);
                    }
                }
        );

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            return new LoadedView(loader.load(), controller);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load DashboardView.fxml", e);
        }
    }

    private LoadedView loadAnalyticsView(Principal principal) {
        URL fxmlUrl = requireResource("/fxml/AnalyticsView.fxml");
        var service = new AnalyticsService(
                Factory.INSTANCE.getServerDao(),
                Factory.INSTANCE.getMetricLogDao(),
                Factory.INSTANCE.getMetricScheduler()
        );
        var controller = new AnalyticsController(
                principal,
                service,
                Factory.INSTANCE.getEventBus(),
                selectedAnalyticsServerId
        );

        var loader = new FXMLLoader(fxmlUrl);
        loader.setController(controller);

        try {
            return new LoadedView(loader.load(), controller);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AnalyticsView.fxml", e);
        }
    }

    private void handleLogout() {
        disposeActiveRootController();
        selectedAnalyticsServerId = null;
        Factory.INSTANCE.getMetricScheduler().stop();
        Factory.INSTANCE.getLoginService().logout();
        showLoginView();
    }

    private void disposeActiveRootController() {
        if (activeRootController != null) {
            activeRootController.dispose();
            activeRootController = null;
        }
        mainLayoutController = null;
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