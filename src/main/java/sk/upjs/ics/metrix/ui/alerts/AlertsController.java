package sk.upjs.ics.metrix.ui.alerts;

import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.alerts.AlertRule;
import sk.upjs.ics.metrix.alerts.ComparisonOperator;
import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.alerts.Severity;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.incidents.Incident;
import sk.upjs.ics.metrix.incidents.IncidentStatus;
import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class AlertsController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(AlertsController.class);
    private static final int PAGE_SIZE = 15;
    private static final DateTimeFormatter TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private record StatusFilterOption(IncidentStatus status) {
        static final StatusFilterOption ALL = new StatusFilterOption(null);
    }

    private record ServerFilterOption(Server server) {
        static final ServerFilterOption ALL = new ServerFilterOption(null);

        Long id() {
            return server == null ? null : server.getId();
        }
    }

    private final Principal principal;
    private final AlertsService alertsService;
    private final EventBus eventBus;

    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private List<Server> accessibleServers = List.of();
    private Set<Long> manageableServerIds = Set.of();
    private Map<Long, String> serverNamesById = Map.of();

    private int currentPage = 1;
    private int totalPages = 1;

    @FXML private Label titleLabel;
    @FXML private Button refreshButton;
    @FXML private TabPane tabPane;
    @FXML private Tab incidentsTab;
    @FXML private Tab rulesTab;

    @FXML private Label incStatusFilterLabel;
    @FXML private ComboBox<StatusFilterOption> incStatusFilterComboBox;
    @FXML private Label incServerFilterLabel;
    @FXML private ComboBox<ServerFilterOption> incServerFilterComboBox;
    @FXML private Button acknowledgeButton;
    @FXML private Button resolveButton;
    @FXML private Button deleteIncidentButton;

    @FXML private TableView<Incident> incidentsTable;
    @FXML private TableColumn<Incident, String> incTimeCol;
    @FXML private TableColumn<Incident, String> incServerCol;
    @FXML private TableColumn<Incident, Severity> incSeverityCol;
    @FXML private TableColumn<Incident, IncidentStatus> incStatusCol;
    @FXML private TableColumn<Incident, String> incValueCol;
    @FXML private TableColumn<Incident, String> incMessageCol;
    @FXML private TableColumn<Incident, String> incNoteCol;

    @FXML private Label pageInfoLabel;
    @FXML private Button prevPageButton;
    @FXML private Button nextPageButton;

    @FXML private Label ruleServerFilterLabel;
    @FXML private ComboBox<ServerFilterOption> ruleServerFilterComboBox;
    @FXML private Button addRuleButton;
    @FXML private Button editRuleButton;
    @FXML private Button toggleRuleButton;
    @FXML private Button deleteRuleButton;

    @FXML private TableView<AlertRule> rulesTable;
    @FXML private TableColumn<AlertRule, String> ruleNameCol;
    @FXML private TableColumn<AlertRule, String> ruleServerCol;
    @FXML private TableColumn<AlertRule, String> ruleConditionCol;
    @FXML private TableColumn<AlertRule, Severity> ruleSeverityCol;
    @FXML private TableColumn<AlertRule, String> ruleDurationCol;
    @FXML private TableColumn<AlertRule, String> ruleCooldownCol;
    @FXML private TableColumn<AlertRule, String> ruleActiveCol;

    public AlertsController(Principal principal, AlertsService alertsService, EventBus eventBus) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.alertsService = Objects.requireNonNull(alertsService, "alertsService cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    @FXML
    public void initialize() {
        setupIconsAndPermissions();
        setupI18nBindings();
        setupFilters();
        setupIncidentsTable();
        setupRulesTable();
        subscribeToEvents();
        updateActionButtonsState();
        loadContextAndDataAsync();
    }

    @FXML
    private void handleRefresh() {
        loadContextAndDataAsync();
    }

    @FXML
    private void handlePrevPage() {
        if (currentPage > 1) {
            currentPage--;
            loadIncidentsAsync();
        }
    }

    @FXML
    private void handleNextPage() {
        if (currentPage < totalPages) {
            currentPage++;
            loadIncidentsAsync();
        }
    }

    @FXML
    private void handleAcknowledge() {
        Incident selected = incidentsTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canManageServer(selected.getServerId())) {
            return;
        }
        runAsync(() -> {
            alertsService.acknowledgeIncident(principal, selected.getId());
            Platform.runLater(this::loadIncidentsAsync);
        });
    }

    @FXML
    private void handleResolve() {
        Incident selected = incidentsTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canManageServer(selected.getServerId())) {
            return;
        }
        var i18n = I18nManager.INSTANCE;
        var dialog = new TextInputDialog();
        dialog.setTitle(i18n.get("alerts.dialog.resolveTitle"));
        dialog.setHeaderText(selected.getMessage());
        dialog.setContentText(i18n.get("alerts.dialog.resolvePrompt"));
        if (incidentsTable.getScene() != null) {
            dialog.initOwner(incidentsTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }

        dialog.showAndWait().ifPresent(note -> runAsync(() -> {
            alertsService.resolveIncident(principal, selected.getId(), note);
            Platform.runLater(this::loadIncidentsAsync);
        }));
    }

    @FXML
    private void handleDeleteIncident() {
        Incident selected = incidentsTable.getSelectionModel().getSelectedItem();
        if (selected == null || !principal.isAdmin()) {
            return;
        }
        if (!confirmDeletion(I18nManager.INSTANCE.get("alerts.confirmDeleteIncident", selected.getId()))) {
            return;
        }
        runAsync(() -> {
            alertsService.deleteIncident(principal, selected.getId());
            Platform.runLater(this::loadIncidentsAsync);
        });
    }

    @FXML
    private void handleAddRule() {
        if (!principal.canOperate() || manageableServers().isEmpty()) {
            return;
        }
        showRuleFormDialog(null);
    }

    @FXML
    private void handleEditRule() {
        AlertRule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (selected != null && canManageServer(selected.getServerId())) {
            showRuleFormDialog(selected);
        }
    }

    @FXML
    private void handleToggleRule() {
        AlertRule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canManageServer(selected.getServerId())) {
            return;
        }
        runAsync(() -> {
            alertsService.toggleRuleActive(principal, selected);
            Platform.runLater(this::loadRulesAsync);
        });
    }

    @FXML
    private void handleDeleteRule() {
        AlertRule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canManageServer(selected.getServerId())) {
            return;
        }
        if (!confirmDeletion(I18nManager.INSTANCE.get("alerts.confirmDeleteRule", selected.getName()))) {
            return;
        }
        runAsync(() -> {
            alertsService.deleteRule(principal, selected.getId());
            Platform.runLater(this::loadRulesAsync);
        });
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
        log.debug("AlertsController disposed");
    }

    private void setupIconsAndPermissions() {
        refreshButton.setGraphic(icon(BootstrapIcons.ARROW_CLOCKWISE, 15));

        acknowledgeButton.setGraphic(icon(BootstrapIcons.CHECK, 16));
        resolveButton.setGraphic(icon(BootstrapIcons.CHECK_ALL, 16));
        deleteIncidentButton.setGraphic(icon(BootstrapIcons.TRASH, 14));
        prevPageButton.setGraphic(icon(BootstrapIcons.CHEVRON_LEFT, 14));
        nextPageButton.setGraphic(icon(BootstrapIcons.CHEVRON_RIGHT, 14));

        addRuleButton.setGraphic(icon(BootstrapIcons.PLUS, 16));
        editRuleButton.setGraphic(icon(BootstrapIcons.PENCIL, 14));
        toggleRuleButton.setGraphic(icon(BootstrapIcons.POWER, 14));
        deleteRuleButton.setGraphic(icon(BootstrapIcons.TRASH, 14));

        boolean canOperate = principal.canOperate();
        boolean isAdmin = principal.isAdmin();

        acknowledgeButton.setVisible(canOperate);
        acknowledgeButton.setManaged(canOperate);
        resolveButton.setVisible(canOperate);
        resolveButton.setManaged(canOperate);
        deleteIncidentButton.setVisible(isAdmin);
        deleteIncidentButton.setManaged(isAdmin);

        addRuleButton.setVisible(canOperate);
        addRuleButton.setManaged(canOperate);
        editRuleButton.setVisible(canOperate);
        editRuleButton.setManaged(canOperate);
        toggleRuleButton.setVisible(canOperate);
        toggleRuleButton.setManaged(canOperate);
        deleteRuleButton.setVisible(canOperate);
        deleteRuleButton.setManaged(canOperate);
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("alerts.title"));
        refreshButton.textProperty().bind(i18n.bind("common.refresh"));
        incidentsTab.textProperty().bind(i18n.bind("alerts.tab.incidents"));
        rulesTab.textProperty().bind(i18n.bind("alerts.tab.rules"));

        incStatusFilterLabel.textProperty().bind(i18n.bind("alerts.filterStatus"));
        incServerFilterLabel.textProperty().bind(i18n.bind("alerts.filterServer"));
        acknowledgeButton.textProperty().bind(i18n.bind("alerts.acknowledge"));
        resolveButton.textProperty().bind(i18n.bind("alerts.resolve"));
        deleteIncidentButton.textProperty().bind(i18n.bind("common.delete"));
        prevPageButton.textProperty().bind(i18n.bind("alerts.prevPage"));
        nextPageButton.textProperty().bind(i18n.bind("alerts.nextPage"));

        incTimeCol.textProperty().bind(i18n.bind("alerts.col.time"));
        incServerCol.textProperty().bind(i18n.bind("alerts.col.server"));
        incSeverityCol.textProperty().bind(i18n.bind("alerts.col.severity"));
        incStatusCol.textProperty().bind(i18n.bind("common.status"));
        incValueCol.textProperty().bind(i18n.bind("alerts.col.value"));
        incMessageCol.textProperty().bind(i18n.bind("alerts.col.message"));
        incNoteCol.textProperty().bind(i18n.bind("alerts.col.note"));

        ruleServerFilterLabel.textProperty().bind(i18n.bind("alerts.filterServer"));
        addRuleButton.textProperty().bind(i18n.bind("common.add"));
        editRuleButton.textProperty().bind(i18n.bind("common.edit"));
        toggleRuleButton.textProperty().bind(i18n.bind("alerts.toggleActive"));
        deleteRuleButton.textProperty().bind(i18n.bind("common.delete"));

        ruleNameCol.textProperty().bind(i18n.bind("alerts.col.ruleName"));
        ruleServerCol.textProperty().bind(i18n.bind("alerts.col.server"));
        ruleConditionCol.textProperty().bind(i18n.bind("alerts.col.condition"));
        ruleSeverityCol.textProperty().bind(i18n.bind("alerts.col.severity"));
        ruleDurationCol.textProperty().bind(i18n.bind("alerts.col.duration"));
        ruleCooldownCol.textProperty().bind(i18n.bind("alerts.col.cooldown"));
        ruleActiveCol.textProperty().bind(i18n.bind("alerts.col.active"));
    }

    private void setupFilters() {
        var statuses = new ArrayList<StatusFilterOption>();
        statuses.add(StatusFilterOption.ALL);
        for (IncidentStatus st : IncidentStatus.values()) {
            statuses.add(new StatusFilterOption(st));
        }
        incStatusFilterComboBox.setItems(FXCollections.observableArrayList(statuses));
        incStatusFilterComboBox.setValue(StatusFilterOption.ALL);
        incStatusFilterComboBox.setCellFactory(lv -> createStatusOptionCell());
        incStatusFilterComboBox.setButtonCell(createStatusOptionCell());

        incServerFilterComboBox.setCellFactory(lv -> createServerOptionCell());
        incServerFilterComboBox.setButtonCell(createServerOptionCell());
        incServerFilterComboBox.setItems(FXCollections.observableArrayList(ServerFilterOption.ALL));
        incServerFilterComboBox.setValue(ServerFilterOption.ALL);

        ruleServerFilterComboBox.setCellFactory(lv -> createServerOptionCell());
        ruleServerFilterComboBox.setButtonCell(createServerOptionCell());
        ruleServerFilterComboBox.setItems(FXCollections.observableArrayList(ServerFilterOption.ALL));
        ruleServerFilterComboBox.setValue(ServerFilterOption.ALL);

        incStatusFilterComboBox.valueProperty().addListener((obs, o, n) -> {
            currentPage = 1;
            loadIncidentsAsync();
        });
        incServerFilterComboBox.valueProperty().addListener((obs, o, n) -> {
            currentPage = 1;
            loadIncidentsAsync();
        });
        ruleServerFilterComboBox.valueProperty().addListener((obs, o, n) -> loadRulesAsync());
    }

    private void setupIncidentsTable() {
        var emptyLabel = new Label();
        emptyLabel.textProperty().bind(I18nManager.INSTANCE.bind("alerts.emptyIncidents"));
        incidentsTable.setPlaceholder(emptyLabel);

        incidentsTable.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(Incident item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("incident-row-critical", "incident-row-high");
                if (empty || item == null || item.getStatus() == IncidentStatus.RESOLVED) {
                    return;
                }
                if (item.getSeverity() == Severity.CRITICAL) {
                    getStyleClass().add("incident-row-critical");
                } else if (item.getSeverity() == Severity.HIGH) {
                    getStyleClass().add("incident-row-high");
                }
            }
        });

        incTimeCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getCreatedAt() != null ? TS_FORMAT.format(c.getValue().getCreatedAt()) : "—"
        ));
        incServerCol.setCellValueFactory(c -> new SimpleStringProperty(
                serverNamesById.getOrDefault(
                        c.getValue().getServerId(),
                        I18nManager.INSTANCE.get("common.serverFallback", c.getValue().getServerId())
                )
        ));
        incSeverityCol.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getSeverity()));
        incSeverityCol.setCellFactory(col -> createSeverityCell());

        incStatusCol.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getStatus()));
        incStatusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(IncidentStatus status, boolean empty) {
                super.updateItem(status, empty);
                getStyleClass().removeAll("status-offline", "status-warning", "status-online");
                if (empty || status == null) {
                    setText(null);
                    return;
                }
                setText(status.name());
                String css = switch (status) {
                    case OPEN -> "status-offline";
                    case ACKNOWLEDGED -> "status-warning";
                    case RESOLVED -> "status-online";
                };
                getStyleClass().add(css);
            }
        });

        incValueCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getTriggeredValue() != null
                        ? String.format(Locale.US, "%.1f", c.getValue().getTriggeredValue())
                        : "—"
        ));
        incMessageCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getMessage()));
        incNoteCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getResolutionNote() != null ? c.getValue().getResolutionNote() : "—"
        ));

        incidentsTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionButtonsState());
    }

    private void setupRulesTable() {
        var emptyLabel = new Label();
        emptyLabel.textProperty().bind(I18nManager.INSTANCE.bind("alerts.emptyRules"));
        rulesTable.setPlaceholder(emptyLabel);

        ruleNameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        ruleServerCol.setCellValueFactory(c -> new SimpleStringProperty(
                serverNamesById.getOrDefault(
                        c.getValue().getServerId(),
                        I18nManager.INSTANCE.get("common.serverFallback", c.getValue().getServerId())
                )
        ));
        ruleConditionCol.setCellValueFactory(c -> {
            AlertRule r = c.getValue();
            String unit = (r.getMetric() == MetricType.TEMP) ? "°C" : "%";
            String formatted = String.format(Locale.US, "%s %s %.1f%s",
                    r.getMetric().name(), r.getOperator().symbol(), r.getThreshold(), unit);
            return new SimpleStringProperty(formatted);
        });
        ruleSeverityCol.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getSeverity()));
        ruleSeverityCol.setCellFactory(col -> createSeverityCell());

        ruleDurationCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getDurationSeconds() + "s"));
        ruleCooldownCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCooldownSeconds() + "s"));
        ruleActiveCol.setCellValueFactory(c -> new SimpleStringProperty(
                I18nManager.INSTANCE.get(c.getValue().isActive() ? "common.on" : "common.off")
        ));

        rulesTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionButtonsState());
    }

    private void subscribeToEvents() {
        subscriptions.add(eventBus.subscribe(MetrixEvent.IncidentChanged.class, event -> {
            if (!disposed.get()) {
                loadIncidentsAsync();
            }
        }));
    }

    private void loadContextAndDataAsync() {
        var worker = new Thread(() -> {
            try {
                AlertsContext context = alertsService.loadContext(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            applyContext(context);
                            loadIncidentsAsync();
                            loadRulesAsync();
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load Alerts context");
            }
        }, "metrix-alerts-context");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyContext(AlertsContext context) {
        this.accessibleServers = context.servers();
        this.manageableServerIds = context.manageableServerIds();
        this.serverNamesById = context.serverNamesById();

        updateServerComboBox(incServerFilterComboBox);
        updateServerComboBox(ruleServerFilterComboBox);
        updateActionButtonsState();
    }

    private void updateServerComboBox(ComboBox<ServerFilterOption> comboBox) {
        Long currentId = comboBox.getValue() != null ? comboBox.getValue().id() : null;
        var options = new ArrayList<ServerFilterOption>();
        options.add(ServerFilterOption.ALL);
        ServerFilterOption toSelect = ServerFilterOption.ALL;

        for (Server srv : accessibleServers) {
            var opt = new ServerFilterOption(srv);
            options.add(opt);
            if (currentId != null && currentId.equals(srv.getId())) {
                toSelect = opt;
            }
        }
        comboBox.setItems(FXCollections.observableArrayList(options));
        comboBox.setValue(toSelect);
    }

    private void loadIncidentsAsync() {
        IncidentStatus statusFilter = incStatusFilterComboBox.getValue() != null
                ? incStatusFilterComboBox.getValue().status()
                : null;
        Long serverId = incServerFilterComboBox.getValue() != null
                ? incServerFilterComboBox.getValue().id()
                : null;
        int requestedPage = currentPage;

        var worker = new Thread(() -> {
            try {
                Page<Incident> page = alertsService.loadIncidentsPage(
                        principal,
                        PageRequest.of(requestedPage, PAGE_SIZE),
                        statusFilter,
                        serverId
                );
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            applyIncidentsPage(page);
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load incidents page");
            }
        }, "metrix-incidents-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyIncidentsPage(Page<Incident> page) {
        totalPages = page.totalPages();
        if (currentPage > totalPages) {
            currentPage = totalPages;
        }

        incidentsTable.setItems(FXCollections.observableArrayList(page.content()));
        prevPageButton.setDisable(!page.hasPrevious());
        nextPageButton.setDisable(!page.hasNext());

        pageInfoLabel.textProperty().unbind();
        pageInfoLabel.textProperty().bind(I18nManager.INSTANCE.bind(
                "alerts.pageInfo",
                page.pageNumber(),
                page.totalPages(),
                page.totalCount()
        ));
        updateActionButtonsState();
    }

    private void loadRulesAsync() {
        Long serverId = ruleServerFilterComboBox.getValue() != null
                ? ruleServerFilterComboBox.getValue().id()
                : null;

        var worker = new Thread(() -> {
            try {
                List<AlertRule> rules = alertsService.loadRules(principal, serverId);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            rulesTable.setItems(FXCollections.observableArrayList(rules));
                            updateActionButtonsState();
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load alert rules");
            }
        }, "metrix-rules-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void showRuleFormDialog(AlertRule existing) {
        var i18n = I18nManager.INSTANCE;
        boolean isEdit = (existing != null);

        List<Server> selectableServers = manageableServers();
        if (selectableServers.isEmpty()) {
            return;
        }

        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get(isEdit ? "alerts.dialog.editRule" : "alerts.dialog.addRule"));
        if (rulesTable.getScene() != null) {
            dialog.initOwner(rulesTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var nameField = new TextField(isEdit ? existing.getName() : "");

        var serverCombo = new ComboBox<Server>(FXCollections.observableArrayList(selectableServers));
        serverCombo.setCellFactory(lv -> createServerNameCell());
        serverCombo.setButtonCell(createServerNameCell());
        Server selectedSrv = selectableServers.get(0);
        if (isEdit) {
            for (Server s : selectableServers) {
                if (existing.getServerId().equals(s.getId())) {
                    selectedSrv = s;
                    break;
                }
            }
        }
        serverCombo.setValue(selectedSrv);

        var metricCombo = new ComboBox<MetricType>(FXCollections.observableArrayList(MetricType.values()));
        metricCombo.setValue(isEdit ? existing.getMetric() : MetricType.CPU);

        var operatorCombo = new ComboBox<ComparisonOperator>(FXCollections.observableArrayList(ComparisonOperator.values()));
        operatorCombo.setValue(isEdit ? existing.getOperator() : ComparisonOperator.GT);

        var thresholdField = new TextField(isEdit ? String.valueOf(existing.getThreshold()) : "85.0");

        var severityCombo = new ComboBox<Severity>(FXCollections.observableArrayList(Severity.values()));
        severityCombo.setValue(isEdit ? existing.getSeverity() : Severity.HIGH);

        var durationSpinner = new Spinner<Integer>(0, 3600, isEdit ? existing.getDurationSeconds() : 5);
        durationSpinner.setEditable(true);

        var cooldownSpinner = new Spinner<Integer>(0, 86400, isEdit ? existing.getCooldownSeconds() : 60);
        cooldownSpinner.setEditable(true);

        var activeCheck = new CheckBox(i18n.get("alerts.field.ruleActive"));
        activeCheck.setSelected(!isEdit || existing.isActive());

        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));

        grid.addRow(0, new Label(i18n.get("alerts.col.ruleName") + ":"), nameField);
        grid.addRow(1, new Label(i18n.get("alerts.col.server") + ":"), serverCombo);
        grid.addRow(2, new Label(i18n.get("alerts.field.metric") + ":"), metricCombo);
        grid.addRow(3, new Label(i18n.get("alerts.field.operator") + ":"), operatorCombo);
        grid.addRow(4, new Label(i18n.get("alerts.field.threshold") + ":"), thresholdField);
        grid.addRow(5, new Label(i18n.get("alerts.col.severity") + ":"), severityCombo);
        grid.addRow(6, new Label(i18n.get("alerts.field.durationSec") + ":"), durationSpinner);
        grid.addRow(7, new Label(i18n.get("alerts.field.cooldownSec") + ":"), cooldownSpinner);
        grid.add(activeCheck, 1, 8);

        dialog.getDialogPane().setContent(grid);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            try {
                double threshold = Double.parseDouble(thresholdField.getText().trim().replace(',', '.'));
                var rule = isEdit ? existing : new AlertRule();
                rule.setName(nameField.getText());
                rule.setServerId(serverCombo.getValue().getId());
                rule.setMetric(metricCombo.getValue());
                rule.setOperator(operatorCombo.getValue());
                rule.setThreshold(threshold);
                rule.setSeverity(severityCombo.getValue());
                rule.setDurationSeconds(durationSpinner.getValue());
                rule.setCooldownSeconds(cooldownSpinner.getValue());
                rule.setActive(activeCheck.isSelected());

                runAsync(() -> {
                    if (isEdit) {
                        alertsService.updateRule(principal, rule);
                    } else {
                        alertsService.createRule(principal, rule);
                    }
                    Platform.runLater(this::loadRulesAsync);
                });
            } catch (NumberFormatException ex) {
                showErrorAlert(I18nManager.INSTANCE.get("alerts.error.invalidThreshold"));
            }
        });
    }

    private void updateActionButtonsState() {
        Incident inc = incidentsTable.getSelectionModel().getSelectedItem();
        boolean canManageInc = inc != null && canManageServer(inc.getServerId());
        acknowledgeButton.setDisable(!canManageInc || inc.getStatus() != IncidentStatus.OPEN);
        resolveButton.setDisable(!canManageInc || inc.getStatus() == IncidentStatus.RESOLVED);
        deleteIncidentButton.setDisable(inc == null || !principal.isAdmin());

        AlertRule rule = rulesTable.getSelectionModel().getSelectedItem();
        boolean canManageRule = rule != null && canManageServer(rule.getServerId());
        addRuleButton.setDisable(!principal.canOperate() || manageableServers().isEmpty());
        editRuleButton.setDisable(!canManageRule);
        toggleRuleButton.setDisable(!canManageRule);
        deleteRuleButton.setDisable(!canManageRule);
    }

    private boolean canManageServer(Long serverId) {
        return serverId != null && (principal.isAdmin() || manageableServerIds.contains(serverId));
    }

    private List<Server> manageableServers() {
        if (principal.isAdmin()) {
            return accessibleServers;
        }
        return accessibleServers.stream()
                .filter(s -> manageableServerIds.contains(s.getId()))
                .toList();
    }

    private <T> TableCell<T, Severity> createSeverityCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(Severity severity, boolean empty) {
                super.updateItem(severity, empty);
                if (empty || severity == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                var badge = new Label(severity.name());
                badge.getStyleClass().addAll("severity-badge", severityCssClass(severity));
                setGraphic(badge);
                setText(null);
            }
        };
    }

    private String severityCssClass(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "severity-critical";
            case HIGH -> "severity-high";
            case MEDIUM -> "severity-medium";
            case LOW -> "severity-low";
        };
    }

    private ListCell<StatusFilterOption> createStatusOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(StatusFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.status() == null) {
                    setText(I18nManager.INSTANCE.get("common.all"));
                } else {
                    setText(item.status().name());
                }
            }
        };
    }

    private ListCell<ServerFilterOption> createServerOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(ServerFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.server() == null) {
                    setText(I18nManager.INSTANCE.get("common.all"));
                } else {
                    setText(item.server().getName());
                }
            }
        };
    }

    private ListCell<Server> createServerNameCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Server item, boolean empty) {
                super.updateItem(item, empty);
                setText((empty || item == null) ? null : item.getName() + " (" + item.getIpAddress() + ")");
            }
        };
    }

    private boolean confirmDeletion(String message) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        if (incidentsTable.getScene() != null) {
            alert.initOwner(incidentsTable.getScene().getWindow());
        }
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void showErrorAlert(String message) {
        var alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        if (incidentsTable.getScene() != null) {
            alert.initOwner(incidentsTable.getScene().getWindow());
        }
        alert.showAndWait();
    }

    private void runAsync(Runnable action) {
        var worker = new Thread(() -> {
            try {
                action.run();
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Alerts operation failed");
                Platform.runLater(() -> showErrorAlert(e.getMessage()));
            }
        }, "metrix-alerts-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private FontIcon icon(BootstrapIcons type, int size) {
        var fontIcon = new FontIcon(type);
        fontIcon.setIconSize(size);
        return fontIcon;
    }
}