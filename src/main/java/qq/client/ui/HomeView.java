package qq.client.ui;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public final class HomeView {
    private final TextField host = new TextField("127.0.0.1");
    private final Button register = new Button("注册");
    private final Button login = new Button("登录");

    public HomeView(Runnable onRegister, Runnable onLogin) {
        register.getStyleClass().add("primary");
        login.getStyleClass().add("primary");
        register.setOnAction(event -> onRegister.run());
        login.setOnAction(event -> onLogin.run());
    }

    public String host() {
        return host.getText() == null ? "" : host.getText().trim();
    }

    public Parent root() {
        Label address = new Label("服务器地址");
        HBox actions = new HBox(12, register, login);
        VBox box = new VBox(12, address, host, actions);
        box.setPadding(new Insets(16));
        return box;
    }
}
