package chat.client.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Shape;
import javafx.stage.Screen;
import javafx.stage.Stage;

final class AuthView {
    private final StackPane root;
    private final StackPane center;
    private final ScrollPane scroll;
    private final VBox card;
    private final Label heading = new Label("登录");
    private final Label state = new Label();
    private final Region signal = new Region();
    private final HBox status = new HBox(7, signal, state);
    private final Label connectionNotice = notice("auth-connection-notice");
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final Label formNotice = notice("auth-form-notice");
    private final Button submit = new Button();
    private final Button changeForm = link("创建账号");
    private final Button changeMode = link("");
    private final Button retry = link("重试");
    private final Button settings = link("连接设置");
    private final TextField address = new TextField();
    private final Label addressNotice = notice("auth-address-notice");
    private final Button useAddress = new Button("测试并使用");
    private final Button restoreAddress = link("恢复默认");
    private final VBox settingsPanel;

    private boolean registering;
    private boolean offline;
    private boolean connecting;
    private boolean ready;
    private boolean testingAddress;
    private boolean submitting;
    private double settingsHeightAdded;

    AuthView(String initialAddress, Runnable onSubmit, Runnable onMode, Runnable onRetry,
             Runnable onUseAddress, Runnable onRestoreAddress) {
        Label brand = new Label("Chat");
        brand.getStyleClass().add("auth-brand");
        heading.getStyleClass().add("auth-heading");
        state.getStyleClass().add("auth-state");
        state.setId("auth-state");
        signal.getStyleClass().add("auth-signal");

        status.setAlignment(Pos.CENTER);
        status.setMaxWidth(Region.USE_PREF_SIZE);
        status.getStyleClass().add("auth-status");

        username.setId("auth-username");
        username.setPromptText("输入用户名");
        password.setId("auth-password");
        password.setPromptText("输入密码");
        username.textProperty().addListener((obs, old, value) -> showFormNotice("", false));
        password.textProperty().addListener((obs, old, value) -> showFormNotice("", false));
        submit.setId("auth-submit");
        submit.getStyleClass().addAll("primary", "auth-submit");
        submit.setMaxWidth(Double.MAX_VALUE);
        submit.setDefaultButton(true);
        submit.setOnAction(event -> onSubmit.run());
        password.setOnAction(event -> {
            event.consume();
            submit.fire();
        });
        changeForm.setId("auth-change-form");
        changeForm.setOnAction(event -> showRegistration(!registering));
        VBox form = new VBox(14, field("用户名", username), field("密码", password), formNotice, submit);
        card = new VBox(14, heading, form, changeForm);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("auth-card");

        address.setId("auth-address");
        address.setPromptText("域名或 IP:端口");
        address.setText(initialAddress);
        address.textProperty().addListener((obs, old, value) -> showAddressNotice("", false));
        address.setOnAction(event -> {
            event.consume();
            useAddress.fire();
        });
        useAddress.setId("auth-use-address");
        useAddress.getStyleClass().add("auth-secondary");
        useAddress.setOnAction(event -> onUseAddress.run());
        restoreAddress.setId("auth-restore-address");
        restoreAddress.setOnAction(event -> onRestoreAddress.run());
        HBox addressActions = new HBox(12, useAddress, restoreAddress);
        addressActions.setAlignment(Pos.CENTER_LEFT);
        settingsPanel = new VBox(10, field("云端服务器", address), addressNotice, addressActions);
        settingsPanel.getStyleClass().add("auth-settings");
        visibleWhenManaged(settingsPanel);
        settingsPanel.setVisible(false);

        settings.setId("auth-settings");
        settings.setOnAction(event -> toggleSettings());
        changeMode.setId("auth-change-mode");
        changeMode.setOnAction(event -> onMode.run());
        retry.setOnAction(event -> onRetry.run());
        visibleWhenManaged(retry);
        HBox utility = new HBox(18, changeMode, settings, retry);
        utility.setAlignment(Pos.CENTER);

        VBox content = new VBox(14, brand, status, connectionNotice, card, utility, settingsPanel);
        content.getStyleClass().add("auth-content");
        content.setAlignment(Pos.CENTER);
        content.setMaxWidth(392);
        content.setMinHeight(Region.USE_PREF_SIZE);
        content.setFillWidth(true);

        center = new StackPane(content);
        center.getStyleClass().add("auth-center");
        center.setMinHeight(Region.USE_PREF_SIZE);
        scroll = new ScrollPane(center);
        scroll.getStyleClass().add("auth-scroll");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFocusTraversable(false);

        CheckBox reduceMotion = Motion.reduceToggle();
        reduceMotion.setId("auth-reduce-motion");
        HBox preferences = new HBox(14, reduceMotion, themeToggle());
        preferences.setAlignment(Pos.CENTER_RIGHT);
        preferences.setPadding(new Insets(13, 16, 0, 16));
        preferences.setMinHeight(Region.USE_PREF_SIZE);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        root = new StackPane(new VBox(preferences, scroll));
        root.getStyleClass().add("auth-screen");
        refreshActions();
    }

    Parent root() {
        return root;
    }

    String username() {
        return username.getText();
    }

    String password() {
        return password.getText();
    }

    String address() {
        return address.getText().strip();
    }

    void setAddress(String value) {
        address.setText(value);
    }

    boolean registering() {
        return registering;
    }

    void showRegistration(boolean value) {
        boolean changed = registering != value;
        registering = value;
        heading.setText(value ? "创建账号" : "登录");
        changeForm.setText(value ? "返回登录" : "创建账号");
        password.clear();
        showFormNotice("", false);
        refreshActions();
        focusForm();
        if (changed) {
            Motion.enter(card, value ? 8 : -8, 0);
        }
    }

    void clearPassword() {
        password.clear();
    }

    void focusForm() {
        TextField field = username.getText().isBlank() ? username : password;
        field.requestFocus();
    }

    void showConnection(boolean offline, boolean connecting, boolean ready, String message) {
        boolean changed = this.offline != offline || this.connecting != connecting || this.ready != ready;
        this.offline = offline;
        this.connecting = connecting;
        this.ready = ready;
        String appearance = connecting ? "pending" : !ready ? "unavailable" : offline ? "local" : "online";
        if (connecting) {
            state.setText(offline ? "正在启动本地服务" : "正在连接云端");
        } else if (ready) {
            state.setText(offline ? "本地" : "云端");
        } else {
            state.setText(offline ? "本地服务不可用" : "云端服务不可用");
        }
        signal.getStyleClass().setAll("auth-signal", appearance);
        if (changed) {
            Motion.fade(status);
        }
        setNotice(connectionNotice, message, !connecting && !ready);
        refreshActions();
    }

    void setTestingAddress(boolean value) {
        testingAddress = value;
        useAddress.setText(value ? "正在测试…" : "测试并使用");
        refreshActions();
    }

    void setSubmitting(boolean value) {
        submitting = value;
        refreshActions();
    }

    boolean canSubmit() {
        return ready && !testingAddress && !submitting;
    }

    void showFormNotice(String text, boolean error) {
        setNotice(formNotice, text, error);
    }

    void showAddressNotice(String text, boolean error) {
        setNotice(addressNotice, text, error);
    }

    private static Button themeToggle() {
        Button button = new Button();
        button.setId("auth-theme-toggle");
        button.getStyleClass().add("auth-theme-toggle");
        button.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        Group sun = new Group(new Circle(8, 8, 3.25));
        sun.setId("auth-theme-sun");
        for (int ray = 0; ray < 8; ray++) {
            double angle = ray * Math.PI / 4;
            double x = Math.cos(angle);
            double y = Math.sin(angle);
            sun.getChildren().add(new Line(8 + 5.5 * x, 8 + 5.5 * y, 8 + 7 * x, 8 + 7 * y));
        }
        sun.getChildren().forEach(part -> part.getStyleClass().add("auth-theme-ray"));
        Shape moon = Shape.subtract(new Circle(8, 8, 6.5), new Circle(11, 5, 6));
        moon.setId("auth-theme-moon");
        moon.getStyleClass().add("auth-theme-crescent");
        Tooltip tooltip = new Tooltip();
        button.setTooltip(tooltip);
        Runnable update = () -> {
            boolean light = Theme.LIGHT.equals(Theme.current());
            String action = light ? "切换到深色主题" : "切换到浅色主题";
            button.setGraphic(light ? moon : sun);
            button.setAccessibleText(action);
            tooltip.setText(action);
        };
        update.run();
        Theme.listen(button, update);
        button.setOnAction(event -> Theme.use(Theme.LIGHT.equals(Theme.current()) ? Theme.BLACK : Theme.LIGHT));
        return button;
    }

    private void toggleSettings() {
        boolean expanded = !settingsPanel.isVisible();
        double width = scroll.getViewportBounds().getWidth();
        double previousContentHeight = expanded ? center.prefHeight(width) : 0;
        settingsPanel.setVisible(expanded);
        settings.setText(expanded ? "收起连接设置" : "连接设置");
        if (expanded) {
            root.applyCss();
        }
        resizeForSettings(expanded, expanded ? center.prefHeight(width) - previousContentHeight : 0);
        if (expanded) {
            Motion.enter(settingsPanel, 0, -6);
            if (!address.isDisabled()) {
                address.requestFocus();
            }
            Platform.runLater(() -> {
                if (settingsPanel.isVisible()) {
                    scroll.setVvalue(1);
                }
            });
        } else {
            scroll.setVvalue(0);
        }
    }

    private void resizeForSettings(boolean expanded, double contentGrowth) {
        if (root.getScene() == null || !(root.getScene().getWindow() instanceof Stage stage)
                || !stage.isShowing() || stage.isMaximized() || stage.isFullScreen()) {
            settingsHeightAdded = 0;
            return;
        }
        double height = stage.getHeight();
        if (expanded) {
            Screen screen = Screen.getScreensForRectangle(stage.getX() + stage.getWidth() / 2, stage.getY(), 1, 1)
                    .stream().findFirst().orElse(Screen.getPrimary());
            double maxHeight = Math.min(stage.getMaxHeight(), screen.getVisualBounds().getMaxY() - stage.getY());
            settingsHeightAdded = Math.max(0, Math.min(Math.ceil(contentGrowth), maxHeight - height));
            if (settingsHeightAdded > 0) {
                stage.setHeight(height + settingsHeightAdded);
            }
        } else if (settingsHeightAdded > 0) {
            stage.setHeight(Math.max(stage.getMinHeight(), height - settingsHeightAdded));
            settingsHeightAdded = 0;
        }
    }

    private void refreshActions() {
        String action = registering ? "注册" : "登录";
        submit.setText(submitting ? (registering ? "注册中…" : "登录中…")
                : offline ? "本地" + action : action);
        submit.setDisable(!canSubmit());
        changeForm.setDisable(submitting);
        username.setDisable(submitting);
        password.setDisable(submitting);
        changeMode.setText(offline ? "切换到云端" : "切换到本地");
        changeMode.setDisable(submitting || testingAddress);
        retry.setVisible(offline && !connecting && !ready);
        retry.setDisable(submitting || testingAddress);
        boolean addressDisabled = connecting || submitting || testingAddress;
        address.setDisable(addressDisabled);
        useAddress.setDisable(addressDisabled);
        restoreAddress.setDisable(addressDisabled);
    }

    private static Label notice(String id) {
        Label label = new Label();
        label.setId(id);
        label.getStyleClass().add("auth-notice");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        visibleWhenManaged(label);
        label.setVisible(false);
        return label;
    }

    private static void setNotice(Label label, String text, boolean error) {
        boolean changed = !text.equals(label.getText());
        label.setText(text);
        label.getStyleClass().remove("auth-error");
        if (error) {
            label.getStyleClass().add("auth-error");
        }
        label.setVisible(!text.isBlank());
        if (changed && label.isVisible()) {
            Motion.fade(label);
        }
    }

    private static VBox field(String name, TextField field) {
        Label label = new Label(name);
        label.setLabelFor(field);
        label.getStyleClass().add("auth-label");
        field.getStyleClass().add("auth-input");
        field.setMaxWidth(Double.MAX_VALUE);
        return new VBox(6, label, field);
    }

    private static Button link(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("auth-link");
        return button;
    }

    private static void visibleWhenManaged(Region region) {
        region.managedProperty().bind(region.visibleProperty());
    }
}
