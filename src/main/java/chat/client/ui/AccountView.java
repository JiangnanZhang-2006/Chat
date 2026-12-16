package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import chat.protocol.Avatar;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.Locale;

public final class AccountView extends ScrollPane {
    private static final long MAX_BYTES = 512L * 1024L;

    private final Label username = new Label();
    private final StackPane portraitSlot = new StackPane();
    private final Button clearAvatar = new Button("恢复默认");
    private final PasswordField oldPassword = new PasswordField();
    private final PasswordField newPassword = new PasswordField();
    private final PasswordField again = new PasswordField();

    public AccountView(AccountActions actions) {
        getStyleClass().add("account-page");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        username.getStyleClass().add("account-name");
        portraitSlot.setAlignment(Pos.CENTER_LEFT);
        portraitSlot.setMaxWidth(72);
        portraitSlot.setPrefHeight(72);
        clearAvatar.setVisible(false);
        clearAvatar.setManaged(false);
        clearAvatar.setOnAction(event -> actions.clearAvatar());
        Button back = new Button("返回");
        back.setOnAction(event -> actions.back());
        Label title = new Label("账号");
        title.getStyleClass().add("account-title");
        Button upload = new Button("上传图片");
        upload.setOnAction(event -> choose(actions));
        Label passwordTitle = new Label("修改密码");
        passwordTitle.getStyleClass().add("account-section");
        limit(oldPassword);
        limit(newPassword);
        limit(again);
        Label oldLabel = new Label("旧密码");
        Label newLabel = new Label("新密码");
        Label againLabel = new Label("再输入一次");
        Button submit = new Button("提交");
        submit.getStyleClass().add("primary");
        submit.setOnAction(event -> submitPassword(actions));
        VBox form = new VBox(12,
                back,
                title,
                username,
                portraitSlot,
                new HBox(8, upload, clearAvatar),
                passwordTitle,
                oldLabel,
                oldPassword,
                newLabel,
                newPassword,
                againLabel,
                again,
                submit);
        form.setPadding(new Insets(16));
        form.setFillWidth(true);
        form.setAlignment(Pos.TOP_LEFT);
        setContent(form);
        OverlayScroll.install(this);
    }

    public void setProfile(String name, String color, Avatar avatar) {
        String shown = name == null ? "" : name;
        username.setText(shown);
        Avatar face = avatar == null ? Avatar.NONE : avatar;
        Portrait portrait = new Portrait(shown, color, face, 72);
        portrait.hideDot();
        portraitSlot.getChildren().setAll(portrait);
        boolean present = face.present();
        clearAvatar.setVisible(present);
        clearAvatar.setManaged(present);
    }

    public void clearPasswords() {
        oldPassword.clear();
        newPassword.clear();
        again.clear();
    }

    private void choose(AccountActions actions) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择图片");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("图片", "*.png", "*.jpg", "*.jpeg"));
        Window window = getScene() == null ? null : getScene().getWindow();
        File file = chooser.showOpenDialog(window);
        if (file == null) {
            return;
        }
        String mime = mimeOf(file.getName());
        if (mime.isEmpty()) {
            Alerts.show("不支持的图片格式");
            return;
        }
        if (file.length() > MAX_BYTES) {
            Alerts.show("图片不能超过 512KB");
            return;
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file.toPath());
        } catch (IOException ex) {
            Alerts.show("无法读取图片");
            return;
        }
        if (bytes.length > MAX_BYTES) {
            Alerts.show("图片不能超过 512KB");
            return;
        }
        actions.uploadAvatar(mime, Base64.getEncoder().encodeToString(bytes));
    }

    private void submitPassword(AccountActions actions) {
        String next = text(newPassword);
        if (next.isBlank()) {
            Alerts.show("新密码不能为空");
            return;
        }
        if (!next.equals(text(again))) {
            Alerts.show("两次新密码不一致");
            return;
        }
        actions.changePassword(text(oldPassword), next);
    }

    private static void limit(PasswordField field) {
        field.setMaxWidth(360);
    }

    private static String text(PasswordField field) {
        return field.getText() == null ? "" : field.getText();
    }

    private static String mimeOf(String filename) {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        return "";
    }
}

interface AccountActions {
    void back();

    void changePassword(String oldPassword, String newPassword);

    void uploadAvatar(String mime, String data);

    void clearAvatar();
}
