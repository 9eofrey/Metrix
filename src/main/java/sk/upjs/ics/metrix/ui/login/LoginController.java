package sk.upjs.ics.metrix.ui.login;

import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import org.kordamp.ikonli.bootstrapicons.BootstrapIcons;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.upjs.ics.metrix.exceptions.AuthenticationException;
import sk.upjs.ics.metrix.security.LoginResult;
import sk.upjs.ics.metrix.security.LoginService;
import sk.upjs.ics.metrix.ui.I18nManager;
import sk.upjs.ics.metrix.ui.ThemeManager;
import sk.upjs.ics.metrix.users.AppLanguage;
import sk.upjs.ics.metrix.users.ThemeMode;

import java.util.Objects;
import java.util.function.Consumer;

public class LoginController {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final LoginService loginService;
    private final Consumer<LoginResult> onLoginSuccess;

    @FXML private ComboBox<AppLanguage> languageComboBox;
    @FXML private Button themeToggleButton;
    @FXML private StackPane logoContainer;
    @FXML private Label titleLabel;
    @FXML private Label subtitleLabel;
    @FXML private Label errorLabel;
    @FXML private Label usernameLabel;
    @FXML private TextField usernameField;
    @FXML private Label passwordLabel;
    @FXML private PasswordField passwordField;
    @FXML private Button loginButton;
    @FXML private ProgressIndicator loadingIndicator;

    public LoginController(LoginService loginService, Consumer<LoginResult> onLoginSuccess) {
        this.loginService = Objects.requireNonNull(loginService, "loginService cannot be null");
        this.onLoginSuccess = Objects.requireNonNull(onLoginSuccess, "onLoginSuccess cannot be null");
    }

    @FXML
    public void initialize() {
        setupIcons();
        setupI18nBindings();
        setupToolbarControls();

        usernameField.setOnAction(e -> passwordField.requestFocus());
        usernameField.textProperty().addListener((obs, oldVal, newVal) -> hideError());
        passwordField.textProperty().addListener((obs, oldVal, newVal) -> hideError());
    }

    @FXML
    private void handleLogin() {
        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        String password = passwordField.getText() == null ? "" : passwordField.getText();

        if (username.isBlank() || password.isBlank()) {
            showErrorKey("login.error.empty");
            return;
        }

        hideError();
        setBusy(true);

        Task<LoginResult> loginTask = new Task<>() {
            @Override
            protected LoginResult call() throws Exception {
                return loginService.login(username, password);
            }
        };

        loginTask.setOnSucceeded(event -> {
            setBusy(false);
            LoginResult result = loginTask.getValue();
            onLoginSuccess.accept(result);
        });

        loginTask.setOnFailed(event -> {
            setBusy(false);
            Throwable ex = loginTask.getException();
            if (ex instanceof AuthenticationException authEx) {
                String msg = authEx.getMessage() == null ? "" : authEx.getMessage().toLowerCase();
                if (msg.contains("deactivated")) {
                    showErrorKey("login.error.inactive");
                } else {
                    showErrorKey("login.error.invalid");
                }
                passwordField.clear();
                passwordField.requestFocus();
            } else {
                log.atError().setCause(ex).log("Unexpected database or system error during login");
                showErrorKey("login.error.db");
            }
        });

        var worker = new Thread(loginTask, "metrix-auth-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void setupIcons() {
        var logoIcon = new FontIcon(BootstrapIcons.HDD_NETWORK);
        logoIcon.setIconSize(38);
        logoContainer.getChildren().setAll(logoIcon);

        var submitIcon = new FontIcon(BootstrapIcons.BOX_ARROW_IN_RIGHT);
        submitIcon.setIconSize(16);
        loginButton.setGraphic(submitIcon);
    }

    private void setupI18nBindings() {
        var i18n = I18nManager.INSTANCE;
        titleLabel.textProperty().bind(i18n.bind("login.title"));
        subtitleLabel.textProperty().bind(i18n.bind("login.subtitle"));
        usernameLabel.textProperty().bind(i18n.bind("login.username"));
        usernameField.promptTextProperty().bind(i18n.bind("login.username"));
        passwordLabel.textProperty().bind(i18n.bind("login.password"));
        passwordField.promptTextProperty().bind(i18n.bind("login.password"));
        loginButton.textProperty().bind(i18n.bind("login.submit"));
    }

    private void setupToolbarControls() {
        languageComboBox.setItems(FXCollections.observableArrayList(AppLanguage.values()));
        languageComboBox.setValue(I18nManager.INSTANCE.getLanguage());
        languageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            if (newLang != null && newLang != I18nManager.INSTANCE.getLanguage()) {
                I18nManager.INSTANCE.setLanguage(newLang);
            }
        });

        updateThemeButtonIcon(ThemeManager.INSTANCE.getTheme());
        themeToggleButton.setOnAction(e -> {
            ThemeMode next = (ThemeManager.INSTANCE.getTheme() == ThemeMode.DARK)
                    ? ThemeMode.LIGHT
                    : ThemeMode.DARK;
            ThemeManager.INSTANCE.applyTheme(next);
            updateThemeButtonIcon(next);
        });
    }

    private void updateThemeButtonIcon(ThemeMode activeMode) {
        var icon = new FontIcon(activeMode == ThemeMode.DARK ? BootstrapIcons.SUN : BootstrapIcons.MOON);
        icon.setIconSize(16);
        themeToggleButton.setGraphic(icon);
    }

    private void setBusy(boolean busy) {
        usernameField.setDisable(busy);
        passwordField.setDisable(busy);
        loginButton.setDisable(busy);
        languageComboBox.setDisable(busy);
        themeToggleButton.setDisable(busy);
        loadingIndicator.setVisible(busy);
        loadingIndicator.setManaged(busy);

        loginButton.textProperty().unbind();
        loginButton.textProperty().bind(I18nManager.INSTANCE.bind(busy ? "login.signingIn" : "login.submit"));
    }

    private void showErrorKey(String i18nKey) {
        errorLabel.textProperty().unbind();
        errorLabel.textProperty().bind(I18nManager.INSTANCE.bind(i18nKey));
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }
}