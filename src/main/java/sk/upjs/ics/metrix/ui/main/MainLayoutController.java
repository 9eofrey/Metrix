package sk.upjs.ics.metrix.ui.main;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.ServerDao;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.LoadedView;
import sk.upjs.ics.metrix.ui.NavSection;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

public class MainLayoutController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(MainLayoutController.class);

    private final Principal principal;
    private final ServerDao serverDao;
    private final EventBus eventBus;
    private final int initialPollIntervalSec;
    private final Runnable onLogout;
    private final Function<NavSection, LoadedView> viewProvider;

    private final Map<NavSection, Button> navButtons = new EnumMap<>(NavSection.class);
    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private FontIcon dbDotIcon;
    private NavSection activeSection;
    private LoadedView currentView;

    @FXML private StackPane brandIconContainer;
    @FXML private Button dashboardNavButton;
    @FXML private Button analyticsNavButton;
    @FXML private Button serversNavButton;
    @FXML private Button alertsNavButton;
    @FXML private Button settingsNavButton;
    @FXML private Label alertsBadgeLabel;

    @FXML private StackPane userIconContainer;
    @FXML private Label usernameLabel;
    @FXML private Label roleBadgeLabel;
    @FXML private Button logoutButton;

    @FXML private StackPane contentArea;

    @FXML private StackPane dbStatusIcon;
    @FXML private Label dbStatusLabel;
    @FXML private StackPane pollingIcon;
    @FXML private Label pollingStatusLabel;
    @FXML private StackPane incidentsIcon;
    @FXML private Label openIncidentsLabel;

    public MainLayoutController(
            Principal principal,
            ServerDao serverDao,
            EventBus eventBus,
            int initialPollIntervalSec,
            Runnable onLogout,
            Function<NavSection, LoadedView> viewProvider
    ) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.serverDao = Objects.requireNonNull(serverDao, "serverDao cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
        this.initialPollIntervalSec = initialPollIntervalSec;
        this.onLogout = Objects.requireNonNull(onLogout, "onLogout cannot be null");
        this.viewProvider = (viewProvider != null) ? viewProvider : this::createPlaceholderView;
    }

    @FXML
    public void initialize() {
        setupSidebar();
        setupUserCard();
        setupStatusBar();
        subscribeToEvents();

        updateDbStatus(true, null);
        updatePollingInterval(initialPollIntervalSec);
        updateOpenIncidents(0L);
        refreshOpenIncidentsAsync();

        navigateTo(NavSection.DASHBOARD);
    }

    public void navigateTo(NavSection section) {
        if (section == null || section == activeSection || disposed.get()) {
            return;
        }

        if (currentView != null) {
            currentView.disposeSafely();
            currentView = null;
        }

        LoadedView loaded = viewProvider.apply(section);
        if (loaded == null) {
            loaded = createPlaceholderView(section);
        }
        currentView = loaded;
        activeSection = section;

        contentArea.getChildren().setAll(loaded.root());
        updateActiveNavStyles(section);
    }

    public NavSection getActiveSection() {
        return activeSection;
    }

    @FXML
    private void showDashboard() {
        navigateTo(NavSection.DASHBOARD);
    }

    @FXML
    private void showAnalytics() {
        navigateTo(NavSection.ANALYTICS);
    }

    @FXML
    private void showServers() {
        navigateTo(NavSection.SERVERS);
    }

    @FXML
    private void showAlerts() {
        navigateTo(NavSection.ALERTS);
    }

    @FXML
    private void showSettings() {
        navigateTo(NavSection.SETTINGS);
    }

    @FXML
    private void handleLogout() {
        dispose();
        onLogout.run();
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        for (EventBus.Subscription sub : subscriptions) {
            sub.close();
        }
        subscriptions.clear();

        if (currentView != null) {
            currentView.disposeSafely();
            currentView = null;
        }
        log.debug("MainLayoutController disposed");
    }

    private void setupSidebar() {
        var brandIcon = new FontIcon(BootstrapIcons.HDD_NETWORK);
        brandIcon.setIconSize(24);
        brandIconContainer.getChildren().setAll(brandIcon);

        navButtons.put(NavSection.DASHBOARD, dashboardNavButton);
        navButtons.put(NavSection.ANALYTICS, analyticsNavButton);
        navButtons.put(NavSection.SERVERS, serversNavButton);
        navButtons.put(NavSection.ALERTS, alertsNavButton);
        navButtons.put(NavSection.SETTINGS, settingsNavButton);

        for (Map.Entry<NavSection, Button> entry : navButtons.entrySet()) {
            NavSection section = entry.getKey();
            Button button = entry.getValue();

            var icon = new FontIcon(section.icon());
            icon.setIconSize(16);
            button.setGraphic(icon);
            button.textProperty().bind(I18nManager.INSTANCE.bind(section.navKey()));
        }
    }

    private void setupUserCard() {
        var userIcon = new FontIcon(BootstrapIcons.PERSON_CIRCLE);
        userIcon.setIconSize(26);
        userIconContainer.getChildren().setAll(userIcon);

        usernameLabel.setText(principal.username());
        roleBadgeLabel.setText(principal.role().name());

        var logoutIcon = new FontIcon(BootstrapIcons.BOX_ARROW_LEFT);
        logoutIcon.setIconSize(15);
        logoutButton.setGraphic(logoutIcon);
        logoutButton.textProperty().bind(I18nManager.INSTANCE.bind("nav.logout"));
    }

    private void setupStatusBar() {
        dbDotIcon = new FontIcon(BootstrapIcons.CIRCLE_FILL);
        dbDotIcon.setIconSize(10);
        dbStatusIcon.getChildren().setAll(dbDotIcon);

        var clockIcon = new FontIcon(BootstrapIcons.CLOCK);
        clockIcon.setIconSize(13);
        pollingIcon.getChildren().setAll(clockIcon);

        var bellIcon = new FontIcon(BootstrapIcons.BELL);
        bellIcon.setIconSize(13);
        incidentsIcon.getChildren().setAll(bellIcon);
    }

    private void subscribeToEvents() {
        subscriptions.add(eventBus.subscribe(MetrixEvent.DatabaseStatusChanged.class, event -> {
            if (disposed.get()) {
                return;
            }
            Platform.runLater(() -> {
                if (!disposed.get()) {
                    updateDbStatus(event.connected(), event.message());
                }
            });
        }));

        subscriptions.add(eventBus.subscribe(MetrixEvent.PollingIntervalChanged.class, event -> {
            if (disposed.get()) {
                return;
            }
            Platform.runLater(() -> {
                if (!disposed.get()) {
                    updatePollingInterval(event.intervalSeconds());
                }
            });
        }));

        subscriptions.add(eventBus.subscribe(MetrixEvent.IncidentChanged.class, event -> {
            if (!disposed.get()) {
                refreshOpenIncidentsAsync();
            }
        }));
    }

    private void updateActiveNavStyles(NavSection active) {
        for (Map.Entry<NavSection, Button> entry : navButtons.entrySet()) {
            Button btn = entry.getValue();
            btn.getStyleClass().remove("nav-button-active");
            if (entry.getKey() == active) {
                btn.getStyleClass().add("nav-button-active");
            }
        }
    }

    private void updateDbStatus(boolean connected, String details) {
        dbDotIcon.getStyleClass().removeAll("db-dot-ok", "db-dot-error");
        dbDotIcon.getStyleClass().add(connected ? "db-dot-ok" : "db-dot-error");

        dbStatusLabel.textProperty().unbind();
        dbStatusLabel.textProperty().bind(I18nManager.INSTANCE.bind(
                connected ? "status.db.connected" : "status.db.disconnected"
        ));
        dbStatusLabel.setTooltip((!connected && details != null && !details.isBlank()) ? new Tooltip(details) : null);
    }

    private void updatePollingInterval(int intervalSec) {
        pollingStatusLabel.textProperty().unbind();
        pollingStatusLabel.textProperty().bind(I18nManager.INSTANCE.bind("status.polling", intervalSec));
    }

    private void updateOpenIncidents(long count) {
        openIncidentsLabel.textProperty().unbind();
        openIncidentsLabel.textProperty().bind(I18nManager.INSTANCE.bind("status.incidents.open", count));

        boolean hasOpen = count > 0;
        alertsBadgeLabel.setText(count > 99 ? "99+" : String.valueOf(count));
        alertsBadgeLabel.setVisible(hasOpen);
        alertsBadgeLabel.setManaged(hasOpen);
    }

    private void refreshOpenIncidentsAsync() {
        var worker = new Thread(() -> {
            try {
                DashboardKpi kpi = serverDao.getDashboardKpi();
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            updateOpenIncidents(kpi.openIncidents());
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to refresh open incidents counter");
            }
        }, "metrix-layout-kpi-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private LoadedView createPlaceholderView(NavSection section) {
        var icon = new FontIcon(section.icon());
        icon.setIconSize(42);

        var title = new Label();
        title.textProperty().bind(I18nManager.INSTANCE.bind(section.titleKey()));
        title.getStyleClass().add("title-2");

        var note = new Label();
        note.textProperty().bind(I18nManager.INSTANCE.bind("placeholder.comingSoon"));
        note.getStyleClass().add("text-muted");

        var box = new VBox(12, icon, title, note);
        box.setAlignment(Pos.CENTER);
        return LoadedView.of(box);
    }
}