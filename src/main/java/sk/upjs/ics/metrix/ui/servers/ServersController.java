package sk.upjs.ics.metrix.ui.servers;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.containers.ContainerStatus;
import sk.upjs.ics.metrix.containers.ServiceContainer;
import sk.upjs.ics.metrix.engine.EventBus;
import sk.upjs.ics.metrix.engine.MetrixEvent;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.servers.ServerStatus;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class ServersController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(ServersController.class);
    private static final DateTimeFormatter TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private record LocationOption(Location location) {
        static final LocationOption ALL = new LocationOption(null);

        Long id() {
            return location == null ? null : location.getId();
        }
    }

    private record TagOption(Tag tag) {
        static final TagOption ALL = new TagOption(null);

        Long id() {
            return tag == null ? null : tag.getId();
        }
    }

    private final Principal principal;
    private final ServersService serversService;
    private final EventBus eventBus;

    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private List<Server> allServers = List.of();
    private List<Location> allLocations = List.of();
    private List<Tag> allTags = List.of();
    private Set<Long> manageableServerIds = Set.of();

    @FXML private Label titleLabel;
    @FXML private Button locationsButton;
    @FXML private Button tagsButton;
    @FXML private Button refreshButton;

    @FXML private TextField searchField;
    @FXML private ComboBox<LocationOption> locationFilterComboBox;
    @FXML private ComboBox<TagOption> tagFilterComboBox;

    @FXML private Button addServerButton;
    @FXML private Button editServerButton;
    @FXML private Button maintenanceButton;
    @FXML private Button deleteServerButton;

    @FXML private TableView<Server> serversTable;
    @FXML private TableColumn<Server, String> srvNameCol;
    @FXML private TableColumn<Server, String> srvIpCol;
    @FXML private TableColumn<Server, String> srvOsCol;
    @FXML private TableColumn<Server, String> srvSpecsCol;
    @FXML private TableColumn<Server, String> srvLocationCol;
    @FXML private TableColumn<Server, Server> srvTagsCol;
    @FXML private TableColumn<Server, String> srvPollingCol;
    @FXML private TableColumn<Server, ServerStatus> srvStatusCol;

    @FXML private Label containersHeadingLabel;
    @FXML private Label selectedServerNameLabel;
    @FXML private Button startContainerButton;
    @FXML private Button stopContainerButton;
    @FXML private Button addContainerButton;
    @FXML private Button editContainerButton;
    @FXML private Button deleteContainerButton;

    @FXML private TableView<ServiceContainer> containersTable;
    @FXML private TableColumn<ServiceContainer, String> cntNameCol;
    @FXML private TableColumn<ServiceContainer, String> cntImageCol;
    @FXML private TableColumn<ServiceContainer, String> cntPortCol;
    @FXML private TableColumn<ServiceContainer, ContainerStatus> cntStatusCol;
    @FXML private TableColumn<ServiceContainer, String> cntUpdatedCol;

    public ServersController(Principal principal, ServersService serversService, EventBus eventBus) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.serversService = Objects.requireNonNull(serversService, "serversService cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus cannot be null");
    }

    @FXML
    public void initialize() {
        setupIconsAndPermissions();
        setupI18nBindings();
        setupFilters();
        setupServersTable();
        setupContainersTable();
        subscribeToEvents();
        updateActionButtonsState();
        loadSnapshotAsync(null);
    }

    @FXML
    private void handleRefresh() {
        Server selected = serversTable.getSelectionModel().getSelectedItem();
        loadSnapshotAsync(selected != null ? selected.getId() : null);
    }

    @FXML
    private void handleAddServer() {
        if (!principal.isAdmin()) {
            return;
        }
        showServerFormDialog(null);
    }

    @FXML
    private void handleEditServer() {
        Server selected = serversTable.getSelectionModel().getSelectedItem();
        if (selected != null && canManage(selected)) {
            showServerFormDialog(selected);
        }
    }

    @FXML
    private void handleToggleMaintenance() {
        Server selected = serversTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canManage(selected)) {
            return;
        }
        runAsync(() -> {
            Server updated = serversService.toggleMaintenanceMode(principal, selected);
            Platform.runLater(() -> loadSnapshotAsync(updated.getId()));
        });
    }

    @FXML
    private void handleDeleteServer() {
        Server selected = serversTable.getSelectionModel().getSelectedItem();
        if (selected == null || !principal.isAdmin()) {
            return;
        }
        if (!confirmDeletion(I18nManager.INSTANCE.get("servers.confirmDeleteServer", selected.getName()))) {
            return;
        }
        runAsync(() -> {
            serversService.deleteServer(principal, selected.getId());
            Platform.runLater(() -> loadSnapshotAsync(null));
        });
    }

    @FXML
    private void handleStartContainer() {
        changeSelectedContainerStatus(ContainerStatus.RUNNING);
    }

    @FXML
    private void handleStopContainer() {
        changeSelectedContainerStatus(ContainerStatus.STOPPED);
    }

    @FXML
    private void handleAddContainer() {
        Server selectedServer = serversTable.getSelectionModel().getSelectedItem();
        if (selectedServer != null && canManage(selectedServer)) {
            showContainerFormDialog(selectedServer, null);
        }
    }

    @FXML
    private void handleEditContainer() {
        Server selectedServer = serversTable.getSelectionModel().getSelectedItem();
        ServiceContainer selectedContainer = containersTable.getSelectionModel().getSelectedItem();
        if (selectedServer != null && selectedContainer != null && canManage(selectedServer)) {
            showContainerFormDialog(selectedServer, selectedContainer);
        }
    }

    @FXML
    private void handleDeleteContainer() {
        Server selectedServer = serversTable.getSelectionModel().getSelectedItem();
        ServiceContainer selectedContainer = containersTable.getSelectionModel().getSelectedItem();
        if (selectedServer == null || selectedContainer == null || !canManage(selectedServer)) {
            return;
        }
        if (!confirmDeletion(I18nManager.INSTANCE.get("servers.confirmDeleteContainer", selectedContainer.getName()))) {
            return;
        }
        runAsync(() -> {
            serversService.deleteContainer(principal, selectedContainer);
            Platform.runLater(() -> loadContainersAsync(selectedServer.getId(), null));
        });
    }

    @FXML
    private void handleManageLocations() {
        showLocationsDialog();
    }

    @FXML
    private void handleManageTags() {
        showTagsDialog();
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
        log.debug("ServersController disposed");
    }

    private void setupIconsAndPermissions() {
        locationsButton.setGraphic(icon(BootstrapIcons.GEO_ALT, 15));
        tagsButton.setGraphic(icon(BootstrapIcons.TAGS, 15));
        refreshButton.setGraphic(icon(BootstrapIcons.ARROW_CLOCKWISE, 15));

        addServerButton.setGraphic(icon(BootstrapIcons.PLUS, 16));
        editServerButton.setGraphic(icon(BootstrapIcons.PENCIL, 14));
        maintenanceButton.setGraphic(icon(BootstrapIcons.WRENCH, 14));
        deleteServerButton.setGraphic(icon(BootstrapIcons.TRASH, 14));

        startContainerButton.setGraphic(icon(BootstrapIcons.PLAY_FILL, 14));
        stopContainerButton.setGraphic(icon(BootstrapIcons.STOP_FILL, 14));
        addContainerButton.setGraphic(icon(BootstrapIcons.PLUS, 16));
        editContainerButton.setGraphic(icon(BootstrapIcons.PENCIL, 14));
        deleteContainerButton.setGraphic(icon(BootstrapIcons.TRASH, 14));

        boolean isAdmin = principal.isAdmin();
        addServerButton.setVisible(isAdmin);
        addServerButton.setManaged(isAdmin);
        deleteServerButton.setVisible(isAdmin);
        deleteServerButton.setManaged(isAdmin);

        boolean canOperate = principal.canOperate();
        editServerButton.setVisible(canOperate);
        editServerButton.setManaged(canOperate);
        maintenanceButton.setVisible(canOperate);
        maintenanceButton.setManaged(canOperate);

        startContainerButton.setVisible(canOperate);
        startContainerButton.setManaged(canOperate);
        stopContainerButton.setVisible(canOperate);
        stopContainerButton.setManaged(canOperate);
        addContainerButton.setVisible(canOperate);
        addContainerButton.setManaged(canOperate);
        editContainerButton.setVisible(canOperate);
        editContainerButton.setManaged(canOperate);
        deleteContainerButton.setVisible(canOperate);
        deleteContainerButton.setManaged(canOperate);
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("servers.title"));
        locationsButton.textProperty().bind(i18n.bind("servers.locations"));
        tagsButton.textProperty().bind(i18n.bind("servers.tags"));
        refreshButton.textProperty().bind(i18n.bind("common.refresh"));
        searchField.promptTextProperty().bind(i18n.bind("common.search"));

        addServerButton.textProperty().bind(i18n.bind("common.add"));
        editServerButton.textProperty().bind(i18n.bind("common.edit"));
        maintenanceButton.textProperty().bind(i18n.bind("servers.maintenance"));
        deleteServerButton.textProperty().bind(i18n.bind("common.delete"));

        srvNameCol.textProperty().bind(i18n.bind("servers.col.name"));
        srvIpCol.textProperty().bind(i18n.bind("servers.col.ip"));
        srvOsCol.textProperty().bind(i18n.bind("servers.col.os"));
        srvSpecsCol.textProperty().bind(i18n.bind("servers.col.specs"));
        srvLocationCol.textProperty().bind(i18n.bind("servers.col.location"));
        srvTagsCol.textProperty().bind(i18n.bind("servers.col.tags"));
        srvPollingCol.textProperty().bind(i18n.bind("servers.col.polling"));
        srvStatusCol.textProperty().bind(i18n.bind("common.status"));

        containersHeadingLabel.textProperty().bind(i18n.bind("servers.containers"));
        startContainerButton.textProperty().bind(i18n.bind("servers.start"));
        stopContainerButton.textProperty().bind(i18n.bind("servers.stop"));
        addContainerButton.textProperty().bind(i18n.bind("common.add"));
        editContainerButton.textProperty().bind(i18n.bind("common.edit"));
        deleteContainerButton.textProperty().bind(i18n.bind("common.delete"));

        cntNameCol.textProperty().bind(i18n.bind("servers.col.name"));
        cntImageCol.textProperty().bind(i18n.bind("servers.col.image"));
        cntPortCol.textProperty().bind(i18n.bind("servers.col.port"));
        cntStatusCol.textProperty().bind(i18n.bind("common.status"));
        cntUpdatedCol.textProperty().bind(i18n.bind("servers.col.updatedAt"));
    }

    private void setupFilters() {
        locationFilterComboBox.setCellFactory(lv -> createLocationOptionCell());
        locationFilterComboBox.setButtonCell(createLocationOptionCell());
        locationFilterComboBox.setItems(FXCollections.observableArrayList(LocationOption.ALL));
        locationFilterComboBox.setValue(LocationOption.ALL);

        tagFilterComboBox.setCellFactory(lv -> createTagOptionCell());
        tagFilterComboBox.setButtonCell(createTagOptionCell());
        tagFilterComboBox.setItems(FXCollections.observableArrayList(TagOption.ALL));
        tagFilterComboBox.setValue(TagOption.ALL);

        searchField.textProperty().addListener((obs, o, n) -> applyServerFilters(null));
        locationFilterComboBox.valueProperty().addListener((obs, o, n) -> applyServerFilters(null));
        tagFilterComboBox.valueProperty().addListener((obs, o, n) -> applyServerFilters(null));
    }

    private void setupServersTable() {
        var emptyLabel = new Label();
        emptyLabel.textProperty().bind(I18nManager.INSTANCE.bind("servers.emptyServers"));
        serversTable.setPlaceholder(emptyLabel);

        srvNameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        srvIpCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getIpAddress()));
        srvOsCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getOs() != null ? c.getValue().getOs() : "—"
        ));
        srvSpecsCol.setCellValueFactory(c -> {
            Server s = c.getValue();
            return new SimpleStringProperty(s.getCpuCores() + "C / " + s.getTotalRamGb() + "G / " + s.getTotalDiskGb() + "G");
        });
        srvLocationCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getLocation() != null ? c.getValue().getLocation().getName() : "—"
        ));
        srvTagsCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue()));
        srvTagsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Server server, boolean empty) {
                super.updateItem(server, empty);
                if (empty || server == null || server.getTags() == null || server.getTags().isEmpty()) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                var flow = new FlowPane(4, 4);
                server.getTags().stream()
                        .sorted(Comparator.comparing(Tag::getName))
                        .forEach(tag -> {
                            var badge = new Label(tag.getName());
                            badge.getStyleClass().add("tag-badge");
                            badge.setStyle("-fx-background-color: " + tag.getColorHex() + ";");
                            flow.getChildren().add(badge);
                        });
                setGraphic(flow);
                setText(null);
            }
        });
        srvPollingCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().isPollingEnabled() ? "ON" : "OFF"));
        srvStatusCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getStatus()));
        srvStatusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerStatus status, boolean empty) {
                super.updateItem(status, empty);
                getStyleClass().removeAll("status-online", "status-warning", "status-offline", "status-maintenance");
                if (empty || status == null) {
                    setText(null);
                    return;
                }
                setText(status.name());
                String css = switch (status) {
                    case ONLINE -> "status-online";
                    case WARNING -> "status-warning";
                    case OFFLINE -> "status-offline";
                    case MAINTENANCE -> "status-maintenance";
                };
                getStyleClass().add(css);
            }
        });

        serversTable.getSelectionModel().selectedItemProperty().addListener((obs, oldSrv, newSrv) -> {
            updateActionButtonsState();
            if (newSrv == null) {
                selectedServerNameLabel.setText("");
                containersTable.getItems().clear();
            } else {
                selectedServerNameLabel.setText("— " + newSrv.getName() + " (" + newSrv.getIpAddress() + ")");
                loadContainersAsync(newSrv.getId(), null);
            }
        });
    }

    private void setupContainersTable() {
        var emptyLabel = new Label();
        emptyLabel.textProperty().bind(I18nManager.INSTANCE.bind("servers.emptyContainers"));
        containersTable.setPlaceholder(emptyLabel);

        cntNameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        cntImageCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getImage()));
        cntPortCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getPort() != null ? String.valueOf(c.getValue().getPort()) : "—"
        ));
        cntStatusCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getStatus()));
        cntStatusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ContainerStatus status, boolean empty) {
                super.updateItem(status, empty);
                getStyleClass().removeAll("status-running", "status-stopped", "status-crashed");
                if (empty || status == null) {
                    setText(null);
                    return;
                }
                setText(status.name());
                String css = switch (status) {
                    case RUNNING -> "status-running";
                    case STOPPED -> "status-stopped";
                    case CRASHED -> "status-crashed";
                };
                getStyleClass().add(css);
            }
        });
        cntUpdatedCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getUpdatedAt() != null ? TS_FORMAT.format(c.getValue().getUpdatedAt()) : "—"
        ));

        containersTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionButtonsState());
    }

    private void subscribeToEvents() {
        subscriptions.add(eventBus.subscribe(MetrixEvent.ServerUpdated.class, event -> {
            if (disposed.get()) {
                return;
            }
            Platform.runLater(() -> {
                if (disposed.get()) {
                    return;
                }
                for (Server s : allServers) {
                    if (event.serverId().equals(s.getId())) {
                        s.setStatus(event.status());
                    }
                }
                serversTable.refresh();
                updateActionButtonsState();
            });
        }));
    }

    private void loadSnapshotAsync(Long selectServerId) {
        var worker = new Thread(() -> {
            try {
                ServersSnapshot snapshot = serversService.loadSnapshot(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            applySnapshot(snapshot, selectServerId);
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load Servers snapshot");
            }
        }, "metrix-servers-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void applySnapshot(ServersSnapshot snapshot, Long selectServerId) {
        this.allServers = snapshot.servers();
        this.allLocations = snapshot.locations();
        this.allTags = snapshot.tags();
        this.manageableServerIds = snapshot.manageableServerIds();

        Long currentLocId = locationFilterComboBox.getValue() != null ? locationFilterComboBox.getValue().id() : null;
        var locOpts = new ArrayList<LocationOption>();
        locOpts.add(LocationOption.ALL);
        LocationOption selectedLocOpt = LocationOption.ALL;
        for (Location loc : allLocations) {
            var opt = new LocationOption(loc);
            locOpts.add(opt);
            if (currentLocId != null && currentLocId.equals(loc.getId())) {
                selectedLocOpt = opt;
            }
        }
        locationFilterComboBox.setItems(FXCollections.observableArrayList(locOpts));
        locationFilterComboBox.setValue(selectedLocOpt);

        Long currentTagId = tagFilterComboBox.getValue() != null ? tagFilterComboBox.getValue().id() : null;
        var tagOpts = new ArrayList<TagOption>();
        tagOpts.add(TagOption.ALL);
        TagOption selectedTagOpt = TagOption.ALL;
        for (Tag tag : allTags) {
            var opt = new TagOption(tag);
            tagOpts.add(opt);
            if (currentTagId != null && currentTagId.equals(tag.getId())) {
                selectedTagOpt = opt;
            }
        }
        tagFilterComboBox.setItems(FXCollections.observableArrayList(tagOpts));
        tagFilterComboBox.setValue(selectedTagOpt);

        applyServerFilters(selectServerId);
    }

    private void applyServerFilters(Long preferredServerId) {
        Long locId = locationFilterComboBox.getValue() != null ? locationFilterComboBox.getValue().id() : null;
        Long tagId = tagFilterComboBox.getValue() != null ? tagFilterComboBox.getValue().id() : null;

        Server previouslySelected = serversTable.getSelectionModel().getSelectedItem();
        Long targetId = (preferredServerId != null)
                ? preferredServerId
                : (previouslySelected != null ? previouslySelected.getId() : null);

        List<Server> filtered = serversService.filterServers(allServers, searchField.getText(), locId, tagId);
        serversTable.setItems(FXCollections.observableArrayList(filtered));

        if (!filtered.isEmpty()) {
            Server toSelect = filtered.get(0);
            if (targetId != null) {
                for (Server srv : filtered) {
                    if (targetId.equals(srv.getId())) {
                        toSelect = srv;
                        break;
                    }
                }
            }
            serversTable.getSelectionModel().select(toSelect);
        } else {
            selectedServerNameLabel.setText("");
            containersTable.getItems().clear();
            updateActionButtonsState();
        }
    }

    private void loadContainersAsync(Long serverId, Long selectContainerId) {
        var worker = new Thread(() -> {
            try {
                List<ServiceContainer> containers = serversService.loadContainersForServer(serverId);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (disposed.get()) {
                            return;
                        }
                        Server current = serversTable.getSelectionModel().getSelectedItem();
                        if (current != null && serverId.equals(current.getId())) {
                            containersTable.setItems(FXCollections.observableArrayList(containers));
                            if (selectContainerId != null) {
                                for (ServiceContainer c : containers) {
                                    if (selectContainerId.equals(c.getId())) {
                                        containersTable.getSelectionModel().select(c);
                                        break;
                                    }
                                }
                            }
                            updateActionButtonsState();
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load containers for server {}", serverId);
            }
        }, "metrix-containers-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void changeSelectedContainerStatus(ContainerStatus targetStatus) {
        Server selectedServer = serversTable.getSelectionModel().getSelectedItem();
        ServiceContainer selectedContainer = containersTable.getSelectionModel().getSelectedItem();
        if (selectedServer == null || selectedContainer == null || !canManage(selectedServer)) {
            return;
        }
        runAsync(() -> {
            ServiceContainer updated = serversService.setContainerStatus(principal, selectedContainer, targetStatus);
            Platform.runLater(() -> loadContainersAsync(selectedServer.getId(), updated.getId()));
        });
    }

    private void updateActionButtonsState() {
        Server selectedSrv = serversTable.getSelectionModel().getSelectedItem();
        boolean canManageSrv = selectedSrv != null && canManage(selectedSrv);

        editServerButton.setDisable(!canManageSrv);
        maintenanceButton.setDisable(!canManageSrv);
        deleteServerButton.setDisable(selectedSrv == null || !principal.isAdmin());

        ServiceContainer selectedCnt = containersTable.getSelectionModel().getSelectedItem();
        addContainerButton.setDisable(!canManageSrv);
        editContainerButton.setDisable(!canManageSrv || selectedCnt == null);
        deleteContainerButton.setDisable(!canManageSrv || selectedCnt == null);
        startContainerButton.setDisable(!canManageSrv || selectedCnt == null || selectedCnt.getStatus() == ContainerStatus.RUNNING);
        stopContainerButton.setDisable(!canManageSrv || selectedCnt == null || selectedCnt.getStatus() == ContainerStatus.STOPPED);
    }

    private boolean canManage(Server server) {
        return server != null && server.getId() != null
                && (principal.isAdmin() || manageableServerIds.contains(server.getId()));
    }

    // --- Діалогові вікна (Server, Container, Locations, Tags) ---

    private void showServerFormDialog(Server existing) {
        var i18n = I18nManager.INSTANCE;
        boolean isEdit = (existing != null);

        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get(isEdit ? "servers.dialog.editServer" : "servers.dialog.addServer"));
        if (serversTable.getScene() != null) {
            dialog.initOwner(serversTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var nameField = new TextField(isEdit ? existing.getName() : "");
        var ipField = new TextField(isEdit ? existing.getIpAddress() : "");
        var osField = new TextField(isEdit && existing.getOs() != null ? existing.getOs() : "");

        var cpuSpinner = new Spinner<Integer>(1, 256, isEdit ? existing.getCpuCores() : 4);
        cpuSpinner.setEditable(true);
        var ramSpinner = new Spinner<Integer>(1, 4096, isEdit ? existing.getTotalRamGb() : 16);
        ramSpinner.setEditable(true);
        var diskSpinner = new Spinner<Integer>(1, 100000, isEdit ? existing.getTotalDiskGb() : 512);
        diskSpinner.setEditable(true);

        var statusCombo = new ComboBox<ServerStatus>(FXCollections.observableArrayList(ServerStatus.values()));
        statusCombo.setValue(isEdit ? existing.getStatus() : ServerStatus.ONLINE);

        var pollingCheck = new CheckBox(i18n.get("servers.field.pollingEnabled"));
        pollingCheck.setSelected(!isEdit || existing.isPollingEnabled());

        var locCombo = new ComboBox<LocationOption>();
        var locItems = new ArrayList<LocationOption>();
        locItems.add(LocationOption.ALL);
        LocationOption currentLoc = LocationOption.ALL;
        for (Location loc : allLocations) {
            var opt = new LocationOption(loc);
            locItems.add(opt);
            if (isEdit && existing.getLocation() != null && loc.getId().equals(existing.getLocation().getId())) {
                currentLoc = opt;
            }
        }
        locCombo.setItems(FXCollections.observableArrayList(locItems));
        locCombo.setValue(currentLoc);
        locCombo.setCellFactory(lv -> createLocationFormCell());
        locCombo.setButtonCell(createLocationFormCell());

        Set<Long> selectedTagIds = new HashSet<>();
        if (isEdit && existing.getTags() != null) {
            existing.getTags().forEach(t -> selectedTagIds.add(t.getId()));
        }
        var tagsBox = new FlowPane(10, 6);
        Map<Tag, CheckBox> tagChecks = new HashMap<>();
        for (Tag tag : allTags) {
            var cb = new CheckBox(tag.getName());
            cb.setSelected(selectedTagIds.contains(tag.getId()));
            tagChecks.put(tag, cb);
            tagsBox.getChildren().add(cb);
        }

        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));

        grid.addRow(0, new Label(i18n.get("servers.col.name") + ":"), nameField);
        grid.addRow(1, new Label(i18n.get("servers.col.ip") + ":"), ipField);
        grid.addRow(2, new Label(i18n.get("servers.col.os") + ":"), osField);
        grid.addRow(3, new Label(i18n.get("servers.field.cpuCores") + ":"), cpuSpinner);
        grid.addRow(4, new Label(i18n.get("servers.field.ramGb") + ":"), ramSpinner);
        grid.addRow(5, new Label(i18n.get("servers.field.diskGb") + ":"), diskSpinner);
        grid.addRow(6, new Label(i18n.get("common.status") + ":"), statusCombo);
        grid.addRow(7, new Label(i18n.get("servers.col.location") + ":"), locCombo);
        grid.addRow(8, new Label(i18n.get("servers.col.tags") + ":"), tagsBox);
        grid.add(pollingCheck, 1, 9);

        dialog.getDialogPane().setContent(grid);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            var target = isEdit ? existing : new Server();
            target.setName(nameField.getText());
            target.setIpAddress(ipField.getText());
            target.setOs(osField.getText().isBlank() ? null : osField.getText().trim());
            target.setCpuCores(cpuSpinner.getValue());
            target.setTotalRamGb(ramSpinner.getValue());
            target.setTotalDiskGb(diskSpinner.getValue());
            target.setStatus(statusCombo.getValue());
            target.setPollingEnabled(pollingCheck.isSelected());
            target.setLocation(locCombo.getValue() != null ? locCombo.getValue().location() : null);

            Set<Tag> chosenTags = new HashSet<>();
            for (Map.Entry<Tag, CheckBox> entry : tagChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    chosenTags.add(entry.getKey());
                }
            }
            target.setTags(chosenTags);

            runAsync(() -> {
                Server saved = isEdit
                        ? serversService.updateServer(principal, target)
                        : serversService.createServer(principal, target);
                Platform.runLater(() -> loadSnapshotAsync(saved.getId()));
            });
        });
    }

    private void showContainerFormDialog(Server server, ServiceContainer existing) {
        var i18n = I18nManager.INSTANCE;
        boolean isEdit = (existing != null);

        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get(isEdit ? "servers.dialog.editContainer" : "servers.dialog.addContainer"));
        if (serversTable.getScene() != null) {
            dialog.initOwner(serversTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var nameField = new TextField(isEdit ? existing.getName() : "");
        var imageField = new TextField(isEdit ? existing.getImage() : "alpine:latest");
        var portField = new TextField(isEdit && existing.getPort() != null ? String.valueOf(existing.getPort()) : "");
        var statusCombo = new ComboBox<ContainerStatus>(FXCollections.observableArrayList(ContainerStatus.values()));
        statusCombo.setValue(isEdit ? existing.getStatus() : ContainerStatus.RUNNING);

        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label(i18n.get("servers.col.name") + ":"), nameField);
        grid.addRow(1, new Label(i18n.get("servers.col.image") + ":"), imageField);
        grid.addRow(2, new Label(i18n.get("servers.field.portOptional") + ":"), portField);
        grid.addRow(3, new Label(i18n.get("common.status") + ":"), statusCombo);

        dialog.getDialogPane().setContent(grid);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            try {
                Integer port = null;
                String rawPort = portField.getText() == null ? "" : portField.getText().trim();
                if (!rawPort.isEmpty()) {
                    port = Integer.parseInt(rawPort);
                }
                var target = isEdit ? existing : new ServiceContainer();
                target.setServerId(server.getId());
                target.setName(nameField.getText());
                target.setImage(imageField.getText());
                target.setPort(port);
                target.setStatus(statusCombo.getValue());

                runAsync(() -> {
                    ServiceContainer saved = isEdit
                            ? serversService.updateContainer(principal, target)
                            : serversService.createContainer(principal, target);
                    Platform.runLater(() -> loadContainersAsync(server.getId(), saved.getId()));
                });
            } catch (NumberFormatException ex) {
                showErrorAlert("Port must be a valid integer between 1 and 65535.");
            }
        });
    }

    private void showLocationsDialog() {
        var i18n = I18nManager.INSTANCE;
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get("servers.locations"));
        if (serversTable.getScene() != null) {
            dialog.initOwner(serversTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        var table = new TableView<Location>(FXCollections.observableArrayList(allLocations));
        table.setPrefHeight(220);
        table.setPrefWidth(480);

        var nameCol = new TableColumn<Location, String>(i18n.get("servers.col.name"));
        nameCol.setPrefWidth(150);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));

        var roomCol = new TableColumn<Location, String>(i18n.get("servers.field.room"));
        roomCol.setPrefWidth(110);
        roomCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getRoomNumber() != null ? c.getValue().getRoomNumber() : "—"
        ));

        var descCol = new TableColumn<Location, String>(i18n.get("servers.field.description"));
        descCol.setPrefWidth(210);
        descCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getDescription() != null ? c.getValue().getDescription() : ""
        ));

        table.getColumns().setAll(List.of(nameCol, roomCol, descCol));

        var root = new VBox(10, table);
        root.setPadding(new Insets(12));

        if (principal.isAdmin()) {
            var nameInput = new TextField();
            nameInput.setPromptText(i18n.get("servers.col.name"));
            var roomInput = new TextField();
            roomInput.setPromptText(i18n.get("servers.field.room"));
            var descInput = new TextField();
            descInput.setPromptText(i18n.get("servers.field.description"));

            var saveBtn = new Button(i18n.get("common.save"));
            saveBtn.getStyleClass().add("accent");
            var clearBtn = new Button(i18n.get("common.cancel"));
            var delBtn = new Button(i18n.get("common.delete"));
            delBtn.getStyleClass().add("danger");
            delBtn.setDisable(true);

            table.getSelectionModel().selectedItemProperty().addListener((obs, o, sel) -> {
                delBtn.setDisable(sel == null);
                if (sel != null) {
                    nameInput.setText(sel.getName());
                    roomInput.setText(sel.getRoomNumber() != null ? sel.getRoomNumber() : "");
                    descInput.setText(sel.getDescription() != null ? sel.getDescription() : "");
                }
            });

            clearBtn.setOnAction(e -> {
                table.getSelectionModel().clearSelection();
                nameInput.clear();
                roomInput.clear();
                descInput.clear();
            });

            saveBtn.setOnAction(e -> {
                Location selected = table.getSelectionModel().getSelectedItem();
                var loc = (selected != null) ? selected : new Location();
                loc.setName(nameInput.getText());
                loc.setRoomNumber(roomInput.getText().isBlank() ? null : roomInput.getText().trim());
                loc.setDescription(descInput.getText().isBlank() ? null : descInput.getText().trim());
                try {
                    serversService.saveLocation(principal, loc);
                    loadSnapshotAsync(null);
                    table.setItems(FXCollections.observableArrayList(allLocations));
                    clearBtn.fire();
                    runAsync(() -> {
                        var fresh = serversService.loadSnapshot(principal).locations();
                        Platform.runLater(() -> table.setItems(FXCollections.observableArrayList(fresh)));
                    });
                } catch (Exception ex) {
                    showErrorAlert(ex.getMessage());
                }
            });

            delBtn.setOnAction(e -> {
                Location selected = table.getSelectionModel().getSelectedItem();
                if (selected == null) {
                    return;
                }
                try {
                    serversService.deleteLocation(principal, selected.getId());
                    loadSnapshotAsync(null);
                    runAsync(() -> {
                        var fresh = serversService.loadSnapshot(principal).locations();
                        Platform.runLater(() -> {
                            table.setItems(FXCollections.observableArrayList(fresh));
                            clearBtn.fire();
                        });
                    });
                } catch (Exception ex) {
                    showErrorAlert(ex.getMessage());
                }
            });

            var formRow = new HBox(8, nameInput, roomInput, descInput);
            HBox.setHgrow(descInput, Priority.ALWAYS);
            var btnRow = new HBox(8, saveBtn, clearBtn, delBtn);
            root.getChildren().addAll(formRow, btnRow);
        }

        dialog.getDialogPane().setContent(root);
        dialog.showAndWait();
    }

    private void showTagsDialog() {
        var i18n = I18nManager.INSTANCE;
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get("servers.tags"));
        if (serversTable.getScene() != null) {
            dialog.initOwner(serversTable.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        var table = new TableView<Tag>(FXCollections.observableArrayList(allTags));
        table.setPrefHeight(220);
        table.setPrefWidth(400);

        var nameCol = new TableColumn<Tag, String>(i18n.get("servers.col.name"));
        nameCol.setPrefWidth(210);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));

        var colorCol = new TableColumn<Tag, String>(i18n.get("servers.field.color"));
        colorCol.setPrefWidth(170);
        colorCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getColorHex()));
        colorCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String hex, boolean empty) {
                super.updateItem(hex, empty);
                if (empty || hex == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                var dot = new Region();
                dot.setMinSize(12, 12);
                dot.setPrefSize(12, 12);
                dot.setStyle("-fx-background-color: " + hex + "; -fx-background-radius: 50%;");
                setGraphic(dot);
                setText(hex);
            }
        });

        table.getColumns().setAll(List.of(nameCol, colorCol));

        var root = new VBox(10, table);
        root.setPadding(new Insets(12));

        if (principal.isAdmin()) {
            var nameInput = new TextField();
            nameInput.setPromptText(i18n.get("servers.col.name"));
            var colorPicker = new ColorPicker(Color.web("#3B82F6"));

            var saveBtn = new Button(i18n.get("common.save"));
            saveBtn.getStyleClass().add("accent");
            var clearBtn = new Button(i18n.get("common.cancel"));
            var delBtn = new Button(i18n.get("common.delete"));
            delBtn.getStyleClass().add("danger");
            delBtn.setDisable(true);

            table.getSelectionModel().selectedItemProperty().addListener((obs, o, sel) -> {
                delBtn.setDisable(sel == null);
                if (sel != null) {
                    nameInput.setText(sel.getName());
                    colorPicker.setValue(Color.web(sel.getColorHex()));
                }
            });

            clearBtn.setOnAction(e -> {
                table.getSelectionModel().clearSelection();
                nameInput.clear();
                colorPicker.setValue(Color.web("#3B82F6"));
            });

            saveBtn.setOnAction(e -> {
                Tag selected = table.getSelectionModel().getSelectedItem();
                var tag = (selected != null) ? selected : new Tag();
                tag.setName(nameInput.getText());
                tag.setColorHex(toHex(colorPicker.getValue()));
                try {
                    serversService.saveTag(principal, tag);
                    loadSnapshotAsync(null);
                    runAsync(() -> {
                        var fresh = serversService.loadSnapshot(principal).tags();
                        Platform.runLater(() -> {
                            table.setItems(FXCollections.observableArrayList(fresh));
                            clearBtn.fire();
                        });
                    });
                } catch (Exception ex) {
                    showErrorAlert(ex.getMessage());
                }
            });

            delBtn.setOnAction(e -> {
                Tag selected = table.getSelectionModel().getSelectedItem();
                if (selected == null) {
                    return;
                }
                try {
                    serversService.deleteTag(principal, selected.getId());
                    loadSnapshotAsync(null);
                    runAsync(() -> {
                        var fresh = serversService.loadSnapshot(principal).tags();
                        Platform.runLater(() -> {
                            table.setItems(FXCollections.observableArrayList(fresh));
                            clearBtn.fire();
                        });
                    });
                } catch (Exception ex) {
                    showErrorAlert(ex.getMessage());
                }
            });

            var formRow = new HBox(8, nameInput, colorPicker);
            formRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(nameInput, Priority.ALWAYS);
            var btnRow = new HBox(8, saveBtn, clearBtn, delBtn);
            root.getChildren().addAll(formRow, btnRow);
        }

        dialog.getDialogPane().setContent(root);
        dialog.showAndWait();
    }

    private ListCell<LocationOption> createLocationOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(LocationOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.location() == null) {
                    setText(I18nManager.INSTANCE.get("common.all"));
                } else {
                    setText(item.location().getName());
                }
            }
        };
    }

    private ListCell<LocationOption> createLocationFormCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(LocationOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.location() == null) {
                    setText(I18nManager.INSTANCE.get("servers.noLocation"));
                } else {
                    setText(item.location().getName());
                }
            }
        };
    }

    private ListCell<TagOption> createTagOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(TagOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else if (item.tag() == null) {
                    setText(I18nManager.INSTANCE.get("common.all"));
                    setGraphic(null);
                } else {
                    setText(item.tag().getName());
                    var dot = new Region();
                    dot.setMinSize(9, 9);
                    dot.setPrefSize(9, 9);
                    dot.setStyle("-fx-background-color: " + item.tag().getColorHex() + "; -fx-background-radius: 50%;");
                    setGraphic(dot);
                }
            }
        };
    }

    private boolean confirmDeletion(String message) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        if (serversTable.getScene() != null) {
            alert.initOwner(serversTable.getScene().getWindow());
        }
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void showErrorAlert(String message) {
        var alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        if (serversTable.getScene() != null) {
            alert.initOwner(serversTable.getScene().getWindow());
        }
        alert.showAndWait();
    }

    private void runAsync(Runnable action) {
        var worker = new Thread(() -> {
            try {
                action.run();
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Servers operation failed");
                Platform.runLater(() -> showErrorAlert(e.getMessage()));
            }
        }, "metrix-servers-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private String toHex(Color color) {
        int r = (int) Math.round(color.getRed() * 255);
        int g = (int) Math.round(color.getGreen() * 255);
        int b = (int) Math.round(color.getBlue() * 255);
        return String.format("#%02X%02X%02X", r, g, b);
    }

    private FontIcon icon(BootstrapIcons type, int size) {
        var fontIcon = new FontIcon(type);
        fontIcon.setIconSize(size);
        return fontIcon;
    }
}