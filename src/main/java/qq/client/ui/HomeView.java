package qq.client.ui;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public final class HomeView {
    private final TextField host = new TextField();
    private final Label address = new Label("在线服务器");
    private final Label mode = new Label();
    private final Label status = new Label();
    private final Button switchMode = new Button();
    private final Button retry = new Button("重试");
    private final Button register = new Button("注册");
    private final Button login = new Button("登录");

    public HomeView(String defaultAddress, Runnable onSwitch, Runnable onRetry, Runnable onRegister, Runnable onLogin) {
        host.setText(defaultAddress);
        host.setPromptText("域名:端口");
        register.getStyleClass().add("primary");
        login.getStyleClass().add("primary");
        register.setOnAction(event -> onRegister.run());
        login.setOnAction(event -> onLogin.run());
        switchMode.setOnAction(event -> onSwitch.run());
        retry.setOnAction(event -> onRetry.run());
        status.setWrapText(true);
    }

    public String host() {
        return host.getText().trim();
    }

    public void update(boolean offline, String message, boolean busy, boolean ready) {
        mode.setText(offline ? "离线模式" : "在线模式");
        switchMode.setText(offline ? "切换到在线" : "切换到离线");
        address.setVisible(!offline);
        address.setManaged(!offline);
        host.setVisible(!offline);
        host.setManaged(!offline);
        host.setDisable(busy);
        status.setText(message);
        retry.setVisible(!busy && !ready);
        retry.setManaged(!busy && !ready);
        register.setDisable(busy || !ready);
        login.setDisable(busy || !ready);
    }

    public Parent root() {
        HBox modes = new HBox(12, mode, switchMode);
        HBox actions = new HBox(12, register, login, retry);
        VBox box = new VBox(12, modes, address, host, status, actions);
        box.setPadding(new Insets(16));
        return box;
    }
}
