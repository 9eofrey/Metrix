package sk.upjs.ics.metrix.ui.dashboard;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.metrics.DashboardKpi;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class DashboardController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(DashboardController.class);
    private static final DateTimeFormatter ALERT_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(ZoneId.systemDefault());

    private record TagFilterOption(Tag tag) {
        static final TagFilterOption ALL = new TagFilterOption(null);

        Long tagId() {
            return tag == null ? null : tag.getId();
        }
    }

    private record ServerCardRefs(
            Label statusLabel,
            ProgressBar cpuBar,
            Label cpuValueLabel,
            ProgressBar ramBar,
            Label ramValueLabel,
            Label tempValueLabel
    ) {
    }

    private final Principal principal;
    private final DashboardService dashboardService;
    private final EventBus eventBus;
    private final Consumer<Long> onServerSelected;
    private final Runnable onOpenAlerts;

    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    private final Map<Long, ServerCardRefs> renderedCards = new HashMap<>();
    private final Map<Long, MetricLog> latestMetricsCache = new HashMap<>();
    private final Map<Long, String> serverNamesById = new HashMap<>();
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private List<Server> allAccessibleServers = List.of();
    private Long selectedTagId = null;

    @FXML private Label titleLabel;
    @FXML private Label filterTagLabel;
    @FXML private ComboBox<TagFilterOption> tagFilterComboBox;
    @FXML private Button refreshButton;

    @FXML private StackPane kpiServersIcon;
    @FXML private Label kpiTotalServersTitle;
    @FXML private Label kpiTotalServersValue;

    @FXML private StackPane kpiOnlineIcon;
    @FXML private Label kpiOnlineServersTitle;
    @FXML private Label kpiOnlineServersValue;
    @FXML private Label kpiWarningServersSubtitle;

    @FXML private StackPane kpiContainersIcon;
    @FXML private Label kpiContainersTitle;
    @FXML private Label kpiContainersValue;

    @FXML private StackPane kpiIncidentsIcon;
    @FXML private Label kpiIncidentsTitle;
    @FXML private Label kpiIncidentsValue;

    @FXML private Label serversHeadingLabel;
    @FXML private Label serverCountLabel;
    @FXML private FlowPane serversFlowPane;
    @FXML private Label emptyServersLabel;

    @FXML private StackPane recentAlertsIcon;
    @FXML private Label recentAlertsTitleLabel;
    @FXML private VBox recentAlertsContainer;
    @FXML private Label emptyAlertsLabel;

    public DashboardController(
            Principal principal,
            DashboardService dashboardService,
            EventBus eventBus,
            Consumer<Long> onServerSelected,
            Runnable onOpenAlerts
    ) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.dashboardService = Objects.requireNonNull(dashboardService, "dashboardService cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
        this.onServerSelected = (onServerSelected != null) ? onServerSelected : id -> {};
        this.onOpenAlerts = (onOpenAlerts != null) ? onOpenAlerts : () -> {};
    }

    @FXML
    public void initialize() {
        setupIcons();
        setupI18nBindings();
        setupTagFilter();
        subscribeToEvents();
        loadDashboardAsync();
    }

    @FXML
    private void handleRefresh() {
        loadDashboardAsync();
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
        renderedCards.clear();
        log.debug("DashboardController disposed");
    }

    private void setupIcons() {
        refreshButton.setGraphic(createIcon(BootstrapIcons.ARROW_CLOCKWISE, 15));
        kpiServersIcon.getChildren().setAll(createIcon(BootstrapIcons.SERVER, 16));
        kpiOnlineIcon.getChildren().setAll(createIcon(BootstrapIcons.CHECK_CIRCLE, 16));
        kpiContainersIcon.getChildren().setAll(createIcon(BootstrapIcons.BOX_SEAM, 16));
        kpiIncidentsIcon.getChildren().setAll(createIcon(BootstrapIcons.EXCLAMATION_TRIANGLE, 16));
        recentAlertsIcon.getChildren().setAll(createIcon(BootstrapIcons.BELL, 16));
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("dashboard.title"));
        filterTagLabel.textProperty().bind(i18n.bind("dashboard.filterTag"));
        refreshButton.textProperty().bind(i18n.bind("common.refresh"));
        kpiTotalServersTitle.textProperty().bind(i18n.bind("dashboard.kpi.servers"));
        kpiOnlineServersTitle.textProperty().bind(i18n.bind("dashboard.kpi.online"));
        kpiContainersTitle.textProperty().bind(i18n.bind("dashboard.kpi.containers"));
        kpiIncidentsTitle.textProperty().bind(i18n.bind("dashboard.kpi.incidents"));
        serversHeadingLabel.textProperty().bind(i18n.bind("dashboard.serversHeading"));
        emptyServersLabel.textProperty().bind(i18n.bind("dashboard.emptyServers"));
        recentAlertsTitleLabel.textProperty().bind(i18n.bind("dashboard.recentAlerts"));
        emptyAlertsLabel.textProperty().bind(i18n.bind("dashboard.emptyAlerts"));
    }

    private void setupTagFilter() {
        tagFilterComboBox.setCellFactory(listView -> createTagFilterCell());
        tagFilterComboBox.setButtonCell(createTagFilterCell());
        tagFilterComboBox.setItems(FXCollections.observableArrayList(TagFilterOption.ALL));
        tagFilterComboBox.setValue(TagFilterOption.ALL);

        tagFilterComboBox.valueProperty().addListener((obs, oldOpt, newOpt) -> {
            selectedTagId = (newOpt == null) ? null : newOpt.tagId();
            renderServerCards();
        });
    }

    private ListCell<TagFilterOption> createTagFilterCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(TagFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                if (item.tag() == null) {
                    setText(I18nManager.INSTANCE.get("common.all"));
                    setGraphic(null);
                } else {
                    setText(item.tag().getName());
                    var dot = new Region();
                    dot.setMinSize(9, 9);
                    dot.setPrefSize(9, 9);
                    dot.setMaxSize(9, 9);
                    dot.setStyle("-fx-background-color: " + item.tag().getColorHex() + "; -fx-background-radius: 50%;");
                    setGraphic(dot);
                }
            }
        };
    }

    private void subscribeToEvents() {
        subscriptions.add(eventBus.subscribe(MetrixEvent.MetricCollected.class, event -> {
            if (disposed.get()) {
                return;
            }
            MetricLog sample = event.metricLog();
            Platform.runLater(() -> {
                if (!disposed.get()) {
                    latestMetricsCache.put(sample.serverId(), sample);
                    ServerCardRefs refs = renderedCards.get(sample.serverId());
                    if (refs != null) {
                        applyMetricToCard(refs, sample);
                    }
                }
            });
        }));

        subscriptions.add(eventBus.subscribe(MetrixEvent.ServerUpdated.class, event -> {
            if (disposed.get()) {
                return;
            }
            Platform.runLater(() -> {
                if (!disposed.get()) {
                    for (Server s : allAccessibleServers) {
                        if (event.serverId().equals(s.getId())) {
                            s.setStatus(event.status());
                        }
                    }
                    ServerCardRefs refs = renderedCards.get(event.serverId());
                    if (refs != null) {
                        applyStatusStyle(refs.statusLabel(), event.status());
                    }
                    loadDashboardAsync();
                }
            });
        }));

        subscriptions.add(eventBus.subscribe(MetrixEvent.IncidentChanged.class, event -> {
            if (!disposed.get()) {
                loadDashboardAsync();
            }
        }));
    }

    private void loadDashboardAsync() {
        var worker = new Thread(() -> {
            try {
                DashboardSnapshot snapshot = dashboardService.loadSnapshot(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            applySnapshot(snapshot);
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load Dashboard snapshot");
            }
        }, "metrix-dashboard-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void applySnapshot(DashboardSnapshot snapshot) {
        updateKpiCards(snapshot.kpi());

        allAccessibleServers = snapshot.servers();
        serverNamesById.clear();
        for (Server server : allAccessibleServers) {
            serverNamesById.put(server.getId(), server.getName());
        }

        latestMetricsCache.clear();
        latestMetricsCache.putAll(snapshot.latestMetrics());

        updateTagFilterOptions(snapshot.tags());
        renderServerCards();
        renderRecentAlerts(snapshot.recentIncidents());
    }

    private void updateKpiCards(DashboardKpi kpi) {
        kpiTotalServersValue.setText(String.valueOf(kpi.totalServers()));
        kpiOnlineServersValue.setText(String.valueOf(kpi.onlineServers()));
        kpiContainersValue.setText(String.valueOf(kpi.runningContainers()));
        kpiIncidentsValue.setText(String.valueOf(kpi.openIncidents()));

        kpiIncidentsValue.getStyleClass().remove("kpi-value-danger");
        if (kpi.openIncidents() > 0) {
            kpiIncidentsValue.getStyleClass().add("kpi-value-danger");
        }

        boolean hasWarnings = kpi.warningServers() > 0;
        kpiWarningServersSubtitle.setVisible(hasWarnings);
        kpiWarningServersSubtitle.setManaged(hasWarnings);
        kpiWarningServersSubtitle.textProperty().unbind();
        if (hasWarnings) {
            kpiWarningServersSubtitle.textProperty().bind(
                    I18nManager.INSTANCE.bind("dashboard.warningCount", kpi.warningServers())
            );
        }
    }

    private void updateTagFilterOptions(List<Tag> tags) {
        var options = new ArrayList<TagFilterOption>();
        options.add(TagFilterOption.ALL);
        TagFilterOption toSelect = TagFilterOption.ALL;

        for (Tag tag : tags) {
            var opt = new TagFilterOption(tag);
            options.add(opt);
            if (selectedTagId != null && selectedTagId.equals(tag.getId())) {
                toSelect = opt;
            }
        }

        tagFilterComboBox.setItems(FXCollections.observableArrayList(options));
        tagFilterComboBox.setValue(toSelect);
    }

    private void renderServerCards() {
        List<Server> filtered = dashboardService.filterServersByTag(allAccessibleServers, selectedTagId);
        serverCountLabel.setText("(" + filtered.size() + ")");

        serversFlowPane.getChildren().clear();
        renderedCards.clear();

        boolean empty = filtered.isEmpty();
        emptyServersLabel.setVisible(empty);
        emptyServersLabel.setManaged(empty);

        for (Server server : filtered) {
            VBox card = buildServerCard(server, latestMetricsCache.get(server.getId()));
            serversFlowPane.getChildren().add(card);
        }
    }

    private VBox buildServerCard(Server server, MetricLog latestMetric) {
        var nameLabel = new Label(server.getName());
        nameLabel.getStyleClass().add("title-4");

        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        var statusLabel = new Label();
        applyStatusStyle(statusLabel, server.getStatus());

        var header = new HBox(8, nameLabel, spacer, statusLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        String locationText = (server.getLocation() != null) ? " • " + server.getLocation().getName() : "";
        var metaLabel = new Label(server.getIpAddress() + locationText);
        metaLabel.getStyleClass().addAll("text-small", "text-muted");

        var cpuBar = new ProgressBar(0);
        cpuBar.setMaxWidth(Double.MAX_VALUE);
        var cpuValueLabel = new Label("—");
        cpuValueLabel.getStyleClass().add("text-small");

        var ramBar = new ProgressBar(0);
        ramBar.setMaxWidth(Double.MAX_VALUE);
        var ramValueLabel = new Label("—");
        ramValueLabel.getStyleClass().add("text-small");

        var tempValueLabel = new Label("—");
        tempValueLabel.getStyleClass().add("text-small");

        var cpuRow = buildMetricRow("CPU", cpuBar, cpuValueLabel);
        var ramRow = buildMetricRow("RAM", ramBar, ramValueLabel);

        var tempIcon = createIcon(BootstrapIcons.THERMOMETER_HALF, 13);
        var specsLabel = new Label(String.format("%dC / %dGB", server.getCpuCores(), server.getTotalRamGb()));
        specsLabel.getStyleClass().addAll("text-small", "text-muted");
        var footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        var tempRow = new HBox(6, tempIcon, tempValueLabel, footerSpacer, specsLabel);
        tempRow.setAlignment(Pos.CENTER_LEFT);

        var tagsPane = new FlowPane(6, 6);
        if (server.getTags() != null && !server.getTags().isEmpty()) {
            server.getTags().stream()
                    .sorted(Comparator.comparing(Tag::getName))
                    .forEach(tag -> {
                        var badge = new Label(tag.getName());
                        badge.getStyleClass().add("tag-badge");
                        badge.setStyle("-fx-background-color: " + tag.getColorHex() + ";");
                        tagsPane.getChildren().add(badge);
                    });
        }

        var card = new VBox(9, header, metaLabel, cpuRow, ramRow, tempRow);
        if (!tagsPane.getChildren().isEmpty()) {
            card.getChildren().add(tagsPane);
        }

        card.setPrefWidth(275);
        card.setMinWidth(250);
        card.getStyleClass().add("server-card");
        card.setOnMouseClicked(e -> onServerSelected.accept(server.getId()));

        var refs = new ServerCardRefs(statusLabel, cpuBar, cpuValueLabel, ramBar, ramValueLabel, tempValueLabel);
        renderedCards.put(server.getId(), refs);
        applyMetricToCard(refs, latestMetric);

        return card;
    }

    private VBox buildMetricRow(String labelText, ProgressBar bar, Label valueLabel) {
        var title = new Label(labelText);
        title.getStyleClass().addAll("text-small", "text-muted");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        var topLine = new HBox(6, title, spacer, valueLabel);
        topLine.setAlignment(Pos.CENTER_LEFT);
        return new VBox(3, topLine, bar);
    }

    private void applyMetricToCard(ServerCardRefs refs, MetricLog metric) {
        if (metric == null) {
            refs.cpuBar().setProgress(0);
            refs.ramBar().setProgress(0);
            refs.cpuValueLabel().setText("—");
            refs.ramValueLabel().setText("—");
            refs.tempValueLabel().setText(I18nManager.INSTANCE.get("dashboard.noMetrics"));
            return;
        }

        updateBar(refs.cpuBar(), metric.cpuUsage());
        refs.cpuValueLabel().setText(String.format(Locale.US, "%.1f%%", metric.cpuUsage()));

        updateBar(refs.ramBar(), metric.ramUsage());
        refs.ramValueLabel().setText(String.format(Locale.US, "%.1f%%", metric.ramUsage()));

        String tempText = (metric.temperature() != null)
                ? String.format(Locale.US, "%.1f °C", metric.temperature())
                : "N/A";
        refs.tempValueLabel().setText(tempText);
    }

    private void updateBar(ProgressBar bar, double percentage) {
        double normalized = Math.max(0.0, Math.min(1.0, percentage / 100.0));
        bar.setProgress(normalized);
        bar.getStyleClass().removeAll("metric-bar-ok", "metric-bar-warn", "metric-bar-high");
        if (percentage >= 85.0) {
            bar.getStyleClass().add("metric-bar-high");
        } else if (percentage >= 70.0) {
            bar.getStyleClass().add("metric-bar-warn");
        } else {
            bar.getStyleClass().add("metric-bar-ok");
        }
    }

    private void applyStatusStyle(Label label, ServerStatus status) {
        ServerStatus effective = (status != null) ? status : ServerStatus.OFFLINE;
        label.setText(effective.name());
        label.getStyleClass().removeAll("status-online", "status-warning", "status-offline", "status-maintenance");
        String cssClass = switch (effective) {
            case ONLINE -> "status-online";
            case WARNING -> "status-warning";
            case OFFLINE -> "status-offline";
            case MAINTENANCE -> "status-maintenance";
        };
        label.getStyleClass().add(cssClass);
    }

    private void renderRecentAlerts(List<Incident> incidents) {
        recentAlertsContainer.getChildren().clear();

        boolean empty = incidents.isEmpty();
        emptyAlertsLabel.setVisible(empty);
        emptyAlertsLabel.setManaged(empty);

        for (Incident incident : incidents) {
            var severityBadge = new Label(incident.getSeverity().name());
            severityBadge.getStyleClass().addAll("severity-badge", severityCssClass(incident.getSeverity()));

            String serverName = serverNamesById.getOrDefault(
                    incident.getServerId(),
                    I18nManager.INSTANCE.get("common.serverFallback", incident.getServerId())
            );
            var serverLabel = new Label(serverName);
            serverLabel.getStyleClass().addAll("text-small", "text-bold");

            var spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            var statusLabel = new Label(incident.getStatus().name());
            statusLabel.getStyleClass().addAll("text-small", "text-muted");

            var topRow = new HBox(6, severityBadge, serverLabel, spacer, statusLabel);
            topRow.setAlignment(Pos.CENTER_LEFT);

            var messageLabel = new Label(incident.getMessage());
            messageLabel.setWrapText(true);
            messageLabel.getStyleClass().add("text-small");

            String timeText = (incident.getCreatedAt() != null)
                    ? ALERT_TIME_FORMAT.format(incident.getCreatedAt())
                    : "";
            var timeLabel = new Label(timeText);
            timeLabel.getStyleClass().addAll("text-small", "text-muted");

            var itemBox = new VBox(5, topRow, messageLabel, timeLabel);
            itemBox.getStyleClass().add("alert-feed-item");
            itemBox.setOnMouseClicked(e -> onOpenAlerts.run());

            recentAlertsContainer.getChildren().add(itemBox);
        }
    }

    private String severityCssClass(Severity severity) {
        if (severity == null) {
            return "severity-medium";
        }
        return switch (severity) {
            case CRITICAL -> "severity-critical";
            case HIGH -> "severity-high";
            case MEDIUM -> "severity-medium";
            case LOW -> "severity-low";
        };
    }

    private FontIcon createIcon(BootstrapIcons iconType, int size) {
        var icon = new FontIcon(iconType);
        icon.setIconSize(size);
        return icon;
    }
}