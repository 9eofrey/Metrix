package sk.upjs.ics.metrix.ui.analytics;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.util.Duration;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.metrics.MetricBucketStats;
import sk.upjs.ics.metrix.metrics.MetricLog;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

public class AnalyticsController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsController.class);
    private static final int MAX_LIVE_POINTS = 120;

    private final Principal principal;
    private final AnalyticsService analyticsService;
    private final EventBus eventBus;
    private final Long initialServerId;

    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    private final Map<AnalyticsTimeRange, ToggleButton> rangeButtons = new EnumMap<>(AnalyticsTimeRange.class);
    private final ToggleGroup rangeToggleGroup = new ToggleGroup();
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private final XYChart.Series<String, Number> cpuSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> ramSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> diskSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> tempSeries = new XYChart.Series<>();

    private AnalyticsTimeRange selectedRange = AnalyticsTimeRange.LAST_15M;
    private double currentPeakCpu = 0.0;
    private Double currentPeakTemp = null;
    private boolean hasPeakCpu = false;

    @FXML private Label titleLabel;
    @FXML private Label serverLabel;
    @FXML private ComboBox<Server> serverComboBox;

    @FXML private ToggleButton range15mButton;
    @FXML private ToggleButton range1hButton;
    @FXML private ToggleButton range6hButton;
    @FXML private ToggleButton range24hButton;

    @FXML private Button refreshButton;
    @FXML private Button simulateSpikeButton;
    @FXML private Label spikeNotificationLabel;

    @FXML private Label avgCpuTitleLabel;
    @FXML private Label avgCpuValueLabel;
    @FXML private Label maxCpuTitleLabel;
    @FXML private Label maxCpuValueLabel;
    @FXML private Label avgRamTitleLabel;
    @FXML private Label avgRamValueLabel;
    @FXML private Label avgDiskTitleLabel;
    @FXML private Label avgDiskValueLabel;
    @FXML private Label maxTempTitleLabel;
    @FXML private Label maxTempValueLabel;

    @FXML private Label noDataLabel;
    @FXML private Label usageChartTitleLabel;
    @FXML private LineChart<String, Number> usageChart;
    @FXML private CategoryAxis usageXAxis;
    @FXML private NumberAxis usageYAxis;

    @FXML private Label tempChartTitleLabel;
    @FXML private LineChart<String, Number> tempChart;
    @FXML private CategoryAxis tempXAxis;
    @FXML private NumberAxis tempYAxis;

    public AnalyticsController(
            Principal principal,
            AnalyticsService analyticsService,
            EventBus eventBus,
            Long initialServerId
    ) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.analyticsService = Objects.requireNonNull(analyticsService, "analyticsService cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
        this.initialServerId = initialServerId;
    }

    @FXML
    public void initialize() {
        setupIconsAndPermissions();
        setupI18nBindings();
        setupServerComboBox();
        setupTimeRangeControls();
        setupCharts();
        subscribeToEvents();
        loadServersAsync();
    }

    @FXML
    private void handleRefresh() {
        Server selected = serverComboBox.getValue();
        if (selected != null) {
            loadAnalyticsAsync(selected.getId(), selectedRange);
        }
    }

    @FXML
    private void handleSimulateSpike() {
        Server selected = serverComboBox.getValue();
        if (selected == null || !principal.canOperate()) {
            return;
        }
        try {
            analyticsService.triggerLoadSpike(principal, selected.getId());
            showSpikeBanner(selected.getName());
        } catch (Exception e) {
            log.atWarn().setCause(e).log("Failed to trigger load spike");
        }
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
        log.debug("AnalyticsController disposed");
    }

    private void setupIconsAndPermissions() {
        var refreshIcon = new FontIcon(BootstrapIcons.ARROW_CLOCKWISE);
        refreshIcon.setIconSize(15);
        refreshButton.setGraphic(refreshIcon);

        var spikeIcon = new FontIcon(BootstrapIcons.LIGHTNING_CHARGE_FILL);
        spikeIcon.setIconSize(15);
        simulateSpikeButton.setGraphic(spikeIcon);

        boolean canOperate = principal.canOperate();
        simulateSpikeButton.setVisible(canOperate);
        simulateSpikeButton.setManaged(canOperate);
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("analytics.title"));
        serverLabel.textProperty().bind(i18n.bind("analytics.server"));
        refreshButton.textProperty().bind(i18n.bind("common.refresh"));
        simulateSpikeButton.textProperty().bind(i18n.bind("analytics.simulateSpike"));

        avgCpuTitleLabel.textProperty().bind(i18n.bind("analytics.stats.avgCpu"));
        maxCpuTitleLabel.textProperty().bind(i18n.bind("analytics.stats.maxCpu"));
        avgRamTitleLabel.textProperty().bind(i18n.bind("analytics.stats.avgRam"));
        avgDiskTitleLabel.textProperty().bind(i18n.bind("analytics.stats.avgDisk"));
        maxTempTitleLabel.textProperty().bind(i18n.bind("analytics.stats.maxTemp"));

        noDataLabel.textProperty().bind(i18n.bind("analytics.noData"));
        usageChartTitleLabel.textProperty().bind(i18n.bind("analytics.chart.usage"));
        tempChartTitleLabel.textProperty().bind(i18n.bind("analytics.chart.temp"));

        cpuSeries.nameProperty().bind(i18n.bind("analytics.series.cpu"));
        ramSeries.nameProperty().bind(i18n.bind("analytics.series.ram"));
        diskSeries.nameProperty().bind(i18n.bind("analytics.series.disk"));
        tempSeries.nameProperty().bind(i18n.bind("analytics.series.temp"));
    }

    private void setupServerComboBox() {
        serverComboBox.setCellFactory(listView -> createServerCell());
        serverComboBox.setButtonCell(createServerCell());
        serverComboBox.valueProperty().addListener((obs, oldSrv, newSrv) -> {
            if (newSrv != null) {
                loadAnalyticsAsync(newSrv.getId(), selectedRange);
            }
        });
    }

    private ListCell<Server> createServerCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Server server, boolean empty) {
                super.updateItem(server, empty);
                if (empty || server == null) {
                    setText(null);
                } else {
                    setText(server.getName() + " (" + server.getIpAddress() + ")");
                }
            }
        };
    }

    private void setupTimeRangeControls() {
        rangeButtons.put(AnalyticsTimeRange.LAST_15M, range15mButton);
        rangeButtons.put(AnalyticsTimeRange.LAST_1H, range1hButton);
        rangeButtons.put(AnalyticsTimeRange.LAST_6H, range6hButton);
        rangeButtons.put(AnalyticsTimeRange.LAST_24H, range24hButton);

        for (Map.Entry<AnalyticsTimeRange, ToggleButton> entry : rangeButtons.entrySet()) {
            AnalyticsTimeRange range = entry.getKey();
            ToggleButton btn = entry.getValue();
            btn.setToggleGroup(rangeToggleGroup);
            btn.setUserData(range);
            btn.textProperty().bind(I18nManager.INSTANCE.bind(range.i18nKey()));
        }

        range15mButton.setSelected(true);
        rangeToggleGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                // Не дозволяємо зняти вибір з усіх кнопок одночасно
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            selectedRange = (AnalyticsTimeRange) newToggle.getUserData();
            Server selectedServer = serverComboBox.getValue();
            if (selectedServer != null) {
                loadAnalyticsAsync(selectedServer.getId(), selectedRange);
            }
        });
    }

    private void setupCharts() {
        usageChart.getData().setAll(List.of(cpuSeries, ramSeries, diskSeries));
        tempChart.getData().setAll(List.of(tempSeries));
    }

    private void subscribeToEvents() {
        subscriptions.add(eventBus.subscribe(MetrixEvent.MetricCollected.class, event -> {
            if (disposed.get()) {
                return;
            }
            MetricLog sample = event.metricLog();
            Platform.runLater(() -> {
                if (disposed.get()) {
                    return;
                }
                Server currentServer = serverComboBox.getValue();
                if (currentServer != null && currentServer.getId().equals(sample.serverId())) {
                    appendLiveSample(sample);
                }
            });
        }));
    }

    private void loadServersAsync() {
        var worker = new Thread(() -> {
            try {
                List<Server> servers = analyticsService.loadAccessibleServers(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            applyServersList(servers);
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load accessible servers for analytics");
            }
        }, "metrix-analytics-servers");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyServersList(List<Server> servers) {
        serverComboBox.setItems(FXCollections.observableArrayList(servers));
        if (servers.isEmpty()) {
            clearChartsAndStats();
            return;
        }

        Server toSelect = servers.get(0);
        if (initialServerId != null) {
            for (Server server : servers) {
                if (initialServerId.equals(server.getId())) {
                    toSelect = server;
                    break;
                }
            }
        }
        serverComboBox.setValue(toSelect);
    }

    private void loadAnalyticsAsync(Long serverId, AnalyticsTimeRange range) {
        var worker = new Thread(() -> {
            try {
                AnalyticsSnapshot snapshot = analyticsService.loadAnalytics(serverId, range);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            Server current = serverComboBox.getValue();
                            if (current != null && current.getId().equals(snapshot.serverId())
                                    && selectedRange == snapshot.timeRange()) {
                                applySnapshot(snapshot);
                            }
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load TimescaleDB analytics snapshot");
            }
        }, "metrix-analytics-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void applySnapshot(AnalyticsSnapshot snapshot) {
        List<MetricBucketStats> buckets = snapshot.buckets();
        boolean empty = buckets.isEmpty();
        noDataLabel.setVisible(empty);
        noDataLabel.setManaged(empty);

        DateTimeFormatter formatter = DateTimeFormatter
                .ofPattern(snapshot.timeRange().axisTimePattern())
                .withZone(ZoneId.systemDefault());

        var cpuPoints = new ArrayList<XYChart.Data<String, Number>>(buckets.size());
        var ramPoints = new ArrayList<XYChart.Data<String, Number>>(buckets.size());
        var diskPoints = new ArrayList<XYChart.Data<String, Number>>(buckets.size());
        var tempPoints = new ArrayList<XYChart.Data<String, Number>>(buckets.size());

        for (MetricBucketStats bucket : buckets) {
            String label = formatter.format(bucket.bucketTime());
            cpuPoints.add(new XYChart.Data<>(label, bucket.avgCpu()));
            ramPoints.add(new XYChart.Data<>(label, bucket.avgRam()));
            diskPoints.add(new XYChart.Data<>(label, bucket.avgDisk()));
            if (bucket.avgTemperature() != null) {
                tempPoints.add(new XYChart.Data<>(label, bucket.avgTemperature()));
            }
        }

        cpuSeries.getData().setAll(cpuPoints);
        ramSeries.getData().setAll(ramPoints);
        diskSeries.getData().setAll(diskPoints);
        tempSeries.getData().setAll(tempPoints);

        applyOverallStats(snapshot.overallStats());
    }

    private void applyOverallStats(Optional<MetricBucketStats> statsOpt) {
        if (statsOpt.isEmpty()) {
            clearStatsLabels();
            return;
        }
        MetricBucketStats stats = statsOpt.get();
        hasPeakCpu = true;
        currentPeakCpu = stats.maxCpu();
        currentPeakTemp = stats.maxTemperature();

        avgCpuValueLabel.setText(formatPercent(stats.avgCpu()));
        maxCpuValueLabel.setText(formatPercent(stats.maxCpu()));
        avgRamValueLabel.setText(formatPercent(stats.avgRam()));
        avgDiskValueLabel.setText(formatPercent(stats.avgDisk()));
        maxTempValueLabel.setText(stats.maxTemperature() != null ? formatTemp(stats.maxTemperature()) : "N/A");
    }

    private void appendLiveSample(MetricLog sample) {
        noDataLabel.setVisible(false);
        noDataLabel.setManaged(false);

        DateTimeFormatter formatter = DateTimeFormatter
                .ofPattern(selectedRange.axisTimePattern())
                .withZone(ZoneId.systemDefault());
        String label = formatter.format(sample.time());

        appendPoint(cpuSeries, label, sample.cpuUsage());
        appendPoint(ramSeries, label, sample.ramUsage());
        appendPoint(diskSeries, label, sample.diskUsage());
        if (sample.temperature() != null) {
            appendPoint(tempSeries, label, sample.temperature());
        }

        if (!hasPeakCpu || sample.cpuUsage() > currentPeakCpu) {
            hasPeakCpu = true;
            currentPeakCpu = sample.cpuUsage();
            maxCpuValueLabel.setText(formatPercent(currentPeakCpu));
        }
        if (sample.temperature() != null && (currentPeakTemp == null || sample.temperature() > currentPeakTemp)) {
            currentPeakTemp = sample.temperature();
            maxTempValueLabel.setText(formatTemp(currentPeakTemp));
        }
    }

    private void appendPoint(XYChart.Series<String, Number> series, String label, double value) {
        var data = series.getData();
        data.add(new XYChart.Data<>(label, value));
        if (data.size() > MAX_LIVE_POINTS) {
            data.remove(0);
        }
    }

    private void clearChartsAndStats() {
        cpuSeries.getData().clear();
        ramSeries.getData().clear();
        diskSeries.getData().clear();
        tempSeries.getData().clear();
        clearStatsLabels();
    }

    private void clearStatsLabels() {
        hasPeakCpu = false;
        currentPeakCpu = 0.0;
        currentPeakTemp = null;
        avgCpuValueLabel.setText("—");
        maxCpuValueLabel.setText("—");
        avgRamValueLabel.setText("—");
        avgDiskValueLabel.setText("—");
        maxTempValueLabel.setText("—");
    }

    private void showSpikeBanner(String serverName) {
        spikeNotificationLabel.textProperty().unbind();
        spikeNotificationLabel.textProperty().bind(
                I18nManager.INSTANCE.bind("analytics.spikeTriggered", serverName)
        );
        spikeNotificationLabel.setVisible(true);
        spikeNotificationLabel.setManaged(true);

        var hideDelay = new PauseTransition(Duration.seconds(6));
        hideDelay.setOnFinished(e -> {
            if (!disposed.get()) {
                spikeNotificationLabel.setVisible(false);
                spikeNotificationLabel.setManaged(false);
            }
        });
        hideDelay.play();
    }

    private String formatPercent(double value) {
        return String.format(Locale.US, "%.1f%%", value);
    }

    private String formatTemp(double value) {
        return String.format(Locale.US, "%.1f °C", value);
    }
}