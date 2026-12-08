package qq.client.ui;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public final class RegisterView {
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final Button submit = new Button("提交");
    private final Button back = new Button("返回");

    public RegisterView(Runnable onSubmit, Runnable onBack) {
        submit.getStyleClass().add("primary");
        submit.setOnAction(event -> onSubmit.run());
        password.setOnAction(event -> onSubmit.run());
        back.setOnAction(event -> onBack.run());
    }

    public String username() {
        return username.getText() == null ? "" : username.getText();
    }

    public String password() {
        return password.getText() == null ? "" : password.getText();
    }

    public Parent root() {
        HBox actions = new HBox(12, submit, back);
        VBox box = new VBox(12,
                new Label("用户名"),
                username,
                new Label("密码"),
                password,
                actions);
        box.setPadding(new Insets(16));
        return box;
    }
}
