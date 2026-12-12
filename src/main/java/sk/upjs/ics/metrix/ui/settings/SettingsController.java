package sk.upjs.ics.metrix.ui.settings;

import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.security.Principal;
import sk.upjs.ics.metrix.ui.DisposableController;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.users.AccessLevel;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.ThemeMode;
import sk.upjs.ics.metrix.users.UserPreferences;
import sk.upjs.ics.metrix.users.UserRole;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public class SettingsController implements DisposableController {

    private static final Logger log = LoggerFactory.getLogger(SettingsController.class);
    private static final DateTimeFormatter TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private record AccessOption(AccessLevel level) {
        static final AccessOption NONE = new AccessOption(null);
    }

    private final Principal principal;
    private final SettingsService settingsService;
    private final AtomicBoolean disposed = new AtomicBoolean(false);
    private ChangeListener<AppLanguage> languageRefreshListener;

    @FXML private Label titleLabel;
    @FXML private TabPane tabPane;
    @FXML private Tab generalTab;
    @FXML private Tab usersTab;

    @FXML private Label appearanceHeadingLabel;
    @FXML private Label themeLabel;
    @FXML private ComboBox<ThemeMode> themeComboBox;
    @FXML private Label languageLabel;
    @FXML private ComboBox<AppLanguage> languageComboBox;
    @FXML private Label monitoringHeadingLabel;
    @FXML private Label pollIntervalLabel;
    @FXML private ComboBox<Integer> pollIntervalComboBox;
    @FXML private Button savePreferencesButton;
    @FXML private Label prefsFeedbackLabel;

    @FXML private Label securityHeadingLabel;
    @FXML private Label profileSummaryLabel;
    @FXML private Label currentPasswordLabel;
    @FXML private PasswordField currentPasswordField;
    @FXML private Label newPasswordLabel;
    @FXML private PasswordField newPasswordField;
    @FXML private Label confirmPasswordLabel;
    @FXML private PasswordField confirmPasswordField;
    @FXML private Button changePasswordButton;
    @FXML private Label passwordFeedbackLabel;

    @FXML private Button addUserButton;
    @FXML private Button editUserButton;
    @FXML private Button resetPasswordButton;
    @FXML private Button serverAccessButton;
    @FXML private Button deleteUserButton;
    @FXML private Button refreshUsersButton;

    @FXML private TableView<AppUser> usersTable;
    @FXML private TableColumn<AppUser, String> userUsernameCol;
    @FXML private TableColumn<AppUser, String> userEmailCol;
    @FXML private TableColumn<AppUser, String> userRoleCol;
    @FXML private TableColumn<AppUser, Boolean> userActiveCol;
    @FXML private TableColumn<AppUser, String> userCreatedCol;

    public SettingsController(Principal principal, SettingsService settingsService) {
        this.principal = Objects.requireNonNull(principal, "principal cannot be null");
        this.settingsService = Objects.requireNonNull(settingsService, "settingsService cannot be null");
    }

    @FXML
    public void initialize() {
        setupIcons();
        setupI18nBindings();
        setupPreferenceControls();

        if (!principal.isAdmin()) {
            tabPane.getTabs().remove(usersTab);
        } else {
            setupUsersTable();
            updateUserActionButtons();
            loadUsersAsync(null);
        }

        loadPreferencesAsync();
    }

    @FXML
    private void handleSavePreferences() {
        ThemeMode selectedTheme = themeComboBox.getValue();
        AppLanguage selectedLang = languageComboBox.getValue();
        Integer selectedInterval = pollIntervalComboBox.getValue();
        if (selectedTheme == null || selectedLang == null || selectedInterval == null) {
            return;
        }

        hideFeedback(prefsFeedbackLabel);
        savePreferencesButton.setDisable(true);

        var worker = new Thread(() -> {
            try {
                UserPreferences saved = settingsService.savePreferences(
                        principal,
                        selectedTheme,
                        selectedLang,
                        selectedInterval
                );
                Platform.runLater(() -> {
                    if (disposed.get()) {
                        return;
                    }
                    savePreferencesButton.setDisable(false);
                    ThemeManager.INSTANCE.applyTheme(saved.getTheme());
                    I18nManager.INSTANCE.setLanguage(saved.getLanguage());
                    showSuccessFeedback(prefsFeedbackLabel, "settings.saved");
                });
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to save user preferences");
                Platform.runLater(() -> {
                    if (!disposed.get()) {
                        savePreferencesButton.setDisable(false);
                        showErrorText(prefsFeedbackLabel, e.getMessage());
                    }
                });
            }
        }, "metrix-settings-save");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    private void handleChangePassword() {
        String current = currentPasswordField.getText();
        String next = newPasswordField.getText();
        String confirm = confirmPasswordField.getText();

        hideFeedback(passwordFeedbackLabel);
        if (next == null || !next.equals(confirm)) {
            showErrorKey(passwordFeedbackLabel, "settings.password.mismatch");
            return;
        }

        changePasswordButton.setDisable(true);
        var worker = new Thread(() -> {
            try {
                settingsService.changeOwnPassword(principal, current, next, confirm);
                Platform.runLater(() -> {
                    if (disposed.get()) {
                        return;
                    }
                    changePasswordButton.setDisable(false);
                    currentPasswordField.clear();
                    newPasswordField.clear();
                    confirmPasswordField.clear();
                    showSuccessFeedback(passwordFeedbackLabel, "settings.password.changed");
                });
            } catch (AuthenticationException authEx) {
                Platform.runLater(() -> {
                    if (!disposed.get()) {
                        changePasswordButton.setDisable(false);
                        showErrorKey(passwordFeedbackLabel, "settings.password.wrongCurrent");
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (!disposed.get()) {
                        changePasswordButton.setDisable(false);
                        showErrorText(passwordFeedbackLabel, e.getMessage());
                    }
                });
            }
        }, "metrix-password-change");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    private void handleRefreshUsers() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        loadUsersAsync(selected != null ? selected.getId() : null);
    }

    @FXML
    private void handleAddUser() {
        if (principal.isAdmin()) {
            showUserFormDialog(null);
        }
    }

    @FXML
    private void handleEditUser() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (principal.isAdmin() && selected != null) {
            showUserFormDialog(selected);
        }
    }

    @FXML
    private void handleResetPassword() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (principal.isAdmin() && selected != null) {
            showResetPasswordDialog(selected);
        }
    }

    @FXML
    private void handleManageServerAccess() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (!principal.isAdmin() || selected == null) {
            return;
        }
        if (selected.getRole() == UserRole.ADMIN) {
            var info = new Alert(
                    Alert.AlertType.INFORMATION,
                    I18nManager.INSTANCE.get("settings.users.access.adminFull"),
                    ButtonType.OK
            );
            if (usersTable.getScene() != null) {
                info.initOwner(usersTable.getScene().getWindow());
            }
            info.showAndWait();
            return;
        }
        loadAndShowServerAccessDialog(selected);
    }

    @FXML
    private void handleDeleteUser() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (!principal.isAdmin() || selected == null || principal.id().equals(selected.getId())) {
            return;
        }
        var confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                I18nManager.INSTANCE.get("settings.users.confirmDelete", selected.getUsername()),
                ButtonType.OK,
                ButtonType.CANCEL
        );
        if (usersTable.getScene() != null) {
            confirm.initOwner(usersTable.getScene().getWindow());
        }
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        runAdminAction(() -> {
            settingsService.deleteUser(principal, selected.getId());
            Platform.runLater(() -> loadUsersAsync(null));
        });
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        if (languageRefreshListener != null) {
            I18nManager.INSTANCE.languageProperty().removeListener(languageRefreshListener);
            languageRefreshListener = null;
        }
        log.debug("SettingsController disposed");
    }

    private void setupIcons() {
        savePreferencesButton.setGraphic(icon(BootstrapIcons.CHECK, 16));
        changePasswordButton.setGraphic(icon(BootstrapIcons.LOCK, 15));

        addUserButton.setGraphic(icon(BootstrapIcons.PLUS, 16));
        editUserButton.setGraphic(icon(BootstrapIcons.PENCIL, 14));
        resetPasswordButton.setGraphic(icon(BootstrapIcons.KEY, 14));
        serverAccessButton.setGraphic(icon(BootstrapIcons.SERVER, 14));
        deleteUserButton.setGraphic(icon(BootstrapIcons.TRASH, 14));
        refreshUsersButton.setGraphic(icon(BootstrapIcons.ARROW_CLOCKWISE, 15));
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("settings.title"));
        generalTab.textProperty().bind(i18n.bind("settings.tab.general"));
        usersTab.textProperty().bind(i18n.bind("settings.tab.users"));

        appearanceHeadingLabel.textProperty().bind(i18n.bind("settings.appearance"));
        themeLabel.textProperty().bind(i18n.bind("settings.theme"));
        languageLabel.textProperty().bind(i18n.bind("settings.language"));
        monitoringHeadingLabel.textProperty().bind(i18n.bind("settings.monitoring"));
        pollIntervalLabel.textProperty().bind(i18n.bind("settings.pollInterval"));
        savePreferencesButton.textProperty().bind(i18n.bind("common.save"));

        securityHeadingLabel.textProperty().bind(i18n.bind("settings.security"));
        profileSummaryLabel.textProperty().bind(i18n.bind(
                "settings.profile.user",
                principal.username(),
                principal.role().name(),
                principal.email()
        ));
        currentPasswordLabel.textProperty().bind(i18n.bind("settings.password.current"));
        newPasswordLabel.textProperty().bind(i18n.bind("settings.password.new"));
        confirmPasswordLabel.textProperty().bind(i18n.bind("settings.password.confirm"));
        changePasswordButton.textProperty().bind(i18n.bind("settings.changePassword"));

        addUserButton.textProperty().bind(i18n.bind("common.add"));
        editUserButton.textProperty().bind(i18n.bind("common.edit"));
        resetPasswordButton.textProperty().bind(i18n.bind("settings.users.resetPassword"));
        serverAccessButton.textProperty().bind(i18n.bind("settings.users.serverAccess"));
        deleteUserButton.textProperty().bind(i18n.bind("common.delete"));
        refreshUsersButton.textProperty().bind(i18n.bind("common.refresh"));

        userUsernameCol.textProperty().bind(i18n.bind("settings.users.col.username"));
        userEmailCol.textProperty().bind(i18n.bind("settings.users.col.email"));
        userRoleCol.textProperty().bind(i18n.bind("settings.users.col.role"));
        userActiveCol.textProperty().bind(i18n.bind("settings.users.col.active"));
        userCreatedCol.textProperty().bind(i18n.bind("settings.users.col.createdAt"));
    }

    private void setupPreferenceControls() {
        themeComboBox.setItems(FXCollections.observableArrayList(ThemeMode.values()));
        themeComboBox.setCellFactory(lv -> createThemeCell());
        themeComboBox.setButtonCell(createThemeCell());

        languageComboBox.setItems(FXCollections.observableArrayList(AppLanguage.values()));

        pollIntervalComboBox.setItems(FXCollections.observableArrayList(1, 2, 5));
        pollIntervalComboBox.setCellFactory(lv -> createPollIntervalCell());
        pollIntervalComboBox.setButtonCell(createPollIntervalCell());

        languageRefreshListener = (obs, oldLang, newLang) -> {
            themeComboBox.setCellFactory(lv -> createThemeCell());
            themeComboBox.setButtonCell(createThemeCell());
            pollIntervalComboBox.setCellFactory(lv -> createPollIntervalCell());
            pollIntervalComboBox.setButtonCell(createPollIntervalCell());
            if (usersTable != null) {
                usersTable.refresh();
            }
        };

        I18nManager.INSTANCE.languageProperty().addListener(languageRefreshListener);
    }

    private void setupUsersTable() {
        var emptyLabel = new Label();
        emptyLabel.textProperty().bind(I18nManager.INSTANCE.bind("settings.users.empty"));
        usersTable.setPlaceholder(emptyLabel);

        userUsernameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUsername()));
        userEmailCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getEmail()));
        userRoleCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getRole().name()));
        userActiveCol.setCellValueFactory(c -> new SimpleBooleanProperty(c.getValue().isActive()));
        userActiveCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Boolean active, boolean empty) {
                super.updateItem(active, empty);
                getStyleClass().removeAll("status-online", "status-offline");
                if (empty || active == null) {
                    setText(null);
                    return;
                }
                String key = active ? "settings.users.status.active" : "settings.users.status.disabled";
                setText(I18nManager.INSTANCE.get(key));
                getStyleClass().add(active ? "status-online" : "status-offline");
            }
        });

        userCreatedCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getCreatedAt() != null ? TS_FORMAT.format(c.getValue().getCreatedAt()) : "—"
        ));

        usersTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateUserActionButtons());
    }

    private void loadPreferencesAsync() {
        var worker = new Thread(() -> {
            try {
                UserPreferences prefs = settingsService.loadPreferences(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            themeComboBox.setValue(prefs.getTheme());
                            languageComboBox.setValue(prefs.getLanguage());
                            pollIntervalComboBox.setValue(prefs.getPollIntervalSec());
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load user preferences");
            }
        }, "metrix-prefs-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void loadUsersAsync(Long selectUserId) {
        var worker = new Thread(() -> {
            try {
                List<AppUser> users = settingsService.loadAllUsers(principal);
                if (!disposed.get()) {
                    Platform.runLater(() -> {
                        if (!disposed.get()) {
                            usersTable.setItems(FXCollections.observableArrayList(users));
                            if (selectUserId != null) {
                                for (AppUser u : users) {
                                    if (selectUserId.equals(u.getId())) {
                                        usersTable.getSelectionModel().select(u);
                                        break;
                                    }
                                }
                            }
                            updateUserActionButtons();
                        }
                    });
                }
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Failed to load users list");
            }
        }, "metrix-users-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void showUserFormDialog(AppUser existing) {
        var i18n = I18nManager.INSTANCE;
        boolean isEdit = (existing != null);

        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get(isEdit ? "settings.users.dialog.edit" : "settings.users.dialog.add"));
        attachOwnerAndCss(dialog);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var usernameField = new TextField(isEdit ? existing.getUsername() : "");
        var emailField = new TextField(isEdit ? existing.getEmail() : "");
        var passwordField = new PasswordField();
        var roleCombo = new ComboBox<UserRole>(FXCollections.observableArrayList(UserRole.values()));
        roleCombo.setValue(isEdit ? existing.getRole() : UserRole.OPERATOR);

        var activeCheck = new CheckBox(i18n.get("settings.users.field.active"));
        activeCheck.setSelected(!isEdit || existing.isActive());

        boolean editingSelf = isEdit && principal.id().equals(existing.getId());
        if (editingSelf) {
            roleCombo.setDisable(true);
            activeCheck.setDisable(true);
        }

        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));

        int row = 0;
        grid.addRow(row++, new Label(i18n.get("settings.users.col.username") + ":"), usernameField);
        grid.addRow(row++, new Label(i18n.get("settings.users.col.email") + ":"), emailField);
        if (!isEdit) {
            grid.addRow(row++, new Label(i18n.get("settings.users.field.password") + ":"), passwordField);
        }
        grid.addRow(row++, new Label(i18n.get("settings.users.col.role") + ":"), roleCombo);
        grid.add(activeCheck, 1, row);

        dialog.getDialogPane().setContent(grid);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            var target = isEdit ? existing : new AppUser();
            target.setUsername(usernameField.getText());
            target.setEmail(emailField.getText());
            target.setRole(roleCombo.getValue());
            target.setActive(activeCheck.isSelected());

            runAdminAction(() -> {
                AppUser saved = isEdit
                        ? settingsService.updateUser(principal, target)
                        : settingsService.createUser(principal, target, passwordField.getText());
                Platform.runLater(() -> loadUsersAsync(saved.getId()));
            });
        });
    }

    private void showResetPasswordDialog(AppUser user) {
        var i18n = I18nManager.INSTANCE;
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get("settings.users.dialog.resetPassword", user.getUsername()));
        attachOwnerAndCss(dialog);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var newPassField = new PasswordField();
        var confirmPassField = new PasswordField();

        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label(i18n.get("settings.password.new") + ":"), newPassField);
        grid.addRow(1, new Label(i18n.get("settings.password.confirm") + ":"), confirmPassField);

        dialog.getDialogPane().setContent(grid);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            String next = newPassField.getText();
            if (next == null || !next.equals(confirmPassField.getText())) {
                showErrorAlert(i18n.get("settings.password.mismatch"));
                return;
            }
            runAdminAction(() -> settingsService.resetUserPassword(principal, user.getId(), next));
        });
    }

    private void loadAndShowServerAccessDialog(AppUser targetUser) {
        runAdminAction(() -> {
            List<ServerAccessEntry> entries = settingsService.loadServerAccessForUser(principal, targetUser.getId());
            Platform.runLater(() -> {
                if (!disposed.get()) {
                    showServerAccessDialog(targetUser, entries);
                }
            });
        });
    }

    private void showServerAccessDialog(AppUser targetUser, List<ServerAccessEntry> entries) {
        var i18n = I18nManager.INSTANCE;
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(i18n.get("settings.users.dialog.accessTitle", targetUser.getUsername()));
        attachOwnerAndCss(dialog);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        var options = new ArrayList<AccessOption>();
        options.add(AccessOption.NONE);
        for (AccessLevel level : AccessLevel.values()) {
            options.add(new AccessOption(level));
        }

        var rowsBox = new VBox(10);
        rowsBox.setPadding(new Insets(10));
        Map<Long, ComboBox<AccessOption>> selectors = new LinkedHashMap<>();

        for (ServerAccessEntry entry : entries) {
            var srv = entry.server();
            var label = new Label(srv.getName() + " (" + srv.getIpAddress() + ")");
            var spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            var combo = new ComboBox<AccessOption>(FXCollections.observableArrayList(options));
            combo.setPrefWidth(155);
            combo.setCellFactory(lv -> createAccessOptionCell());
            combo.setButtonCell(createAccessOptionCell());

            AccessOption current = AccessOption.NONE;
            for (AccessOption opt : options) {
                if (Objects.equals(opt.level(), entry.accessLevel())) {
                    current = opt;
                    break;
                }
            }
            combo.setValue(current);

            selectors.put(srv.getId(), combo);
            var row = new HBox(12, label, spacer, combo);
            row.setAlignment(Pos.CENTER_LEFT);
            rowsBox.getChildren().add(row);
        }

        var scroll = new ScrollPane(rowsBox);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(460, 280);
        dialog.getDialogPane().setContent(scroll);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn != ButtonType.OK) {
                return;
            }
            Map<Long, AccessLevel> updatedAccess = new LinkedHashMap<>();
            for (Map.Entry<Long, ComboBox<AccessOption>> e : selectors.entrySet()) {
                AccessOption chosen = e.getValue().getValue();
                updatedAccess.put(e.getKey(), chosen != null ? chosen.level() : null);
            }
            runAdminAction(() -> settingsService.saveServerAccessForUser(principal, targetUser.getId(), updatedAccess));
        });
    }

    private void updateUserActionButtons() {
        AppUser selected = usersTable.getSelectionModel().getSelectedItem();
        boolean hasSelection = selected != null;
        boolean isSelf = hasSelection && principal.id().equals(selected.getId());

        editUserButton.setDisable(!hasSelection);
        resetPasswordButton.setDisable(!hasSelection);
        serverAccessButton.setDisable(!hasSelection);
        deleteUserButton.setDisable(!hasSelection || isSelf);
    }

    private ListCell<ThemeMode> createThemeCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(ThemeMode mode, boolean empty) {
                super.updateItem(mode, empty);
                if (empty || mode == null) {
                    setText(null);
                } else {
                    String key = (mode == ThemeMode.LIGHT) ? "settings.theme.light" : "settings.theme.dark";
                    setText(I18nManager.INSTANCE.get(key));
                }
            }
        };
    }

    private ListCell<Integer> createPollIntervalCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Integer seconds, boolean empty) {
                super.updateItem(seconds, empty);
                if (empty || seconds == null) {
                    setText(null);
                } else {
                    setText(I18nManager.INSTANCE.get("settings.pollOption", seconds));
                }
            }
        };
    }

    private ListCell<AccessOption> createAccessOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(AccessOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.level() == null) {
                    setText(I18nManager.INSTANCE.get("settings.users.access.none"));
                } else {
                    setText(item.level().name());
                }
            }
        };
    }

    private void showSuccessFeedback(Label label, String i18nKey) {
        label.getStyleClass().removeAll("login-error-label", "banner-success");
        label.getStyleClass().add("banner-success");
        label.textProperty().unbind();
        label.textProperty().bind(I18nManager.INSTANCE.bind(i18nKey));
        label.setVisible(true);
        label.setManaged(true);
    }

    private void showErrorKey(Label label, String i18nKey) {
        label.getStyleClass().removeAll("login-error-label", "banner-success");
        label.getStyleClass().add("login-error-label");
        label.textProperty().unbind();
        label.textProperty().bind(I18nManager.INSTANCE.bind(i18nKey));
        label.setVisible(true);
        label.setManaged(true);
    }

    private void showErrorText(Label label, String rawMessage) {
        label.getStyleClass().removeAll("login-error-label", "banner-success");
        label.getStyleClass().add("login-error-label");
        label.textProperty().unbind();
        label.setText(rawMessage);
        label.setVisible(true);
        label.setManaged(true);
    }

    private void hideFeedback(Label label) {
        label.setVisible(false);
        label.setManaged(false);
    }

    private void attachOwnerAndCss(Dialog<?> dialog) {
        if (tabPane.getScene() != null) {
            dialog.initOwner(tabPane.getScene().getWindow());
            ThemeManager.INSTANCE.attachCustomCss(dialog.getDialogPane().getScene());
        }
    }

    private void showErrorAlert(String message) {
        var alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        if (tabPane.getScene() != null) {
            alert.initOwner(tabPane.getScene().getWindow());
        }
        alert.showAndWait();
    }

    private void runAdminAction(Runnable action) {
        var worker = new Thread(() -> {
            try {
                action.run();
            } catch (Exception e) {
                log.atWarn().setCause(e).log("Admin user management operation failed");
                Platform.runLater(() -> showErrorAlert(e.getMessage()));
            }
        }, "metrix-admin-users-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private FontIcon icon(BootstrapIcons type, int size) {
        var fontIcon = new FontIcon(type);
        fontIcon.setIconSize(size);
        return fontIcon;
    }
}