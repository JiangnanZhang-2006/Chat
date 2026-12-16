package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import chat.protocol.Avatar;

import java.util.function.Consumer;

public final class AddFriendWindow {
    private final Stage stage = new Stage();
    private final TextField name = new TextField();
    private final VBox result = new VBox();
    private final Consumer<String> onSearch;
    private final Consumer<String> onAdd;
    private String shown = "";
    private String currentColor = "";
    private Avatar currentAvatar = Avatar.NONE;
    private boolean editing;

    public AddFriendWindow(Window owner, Consumer<String> onSearch, Consumer<String> onAdd) {
        this.onSearch = onSearch;
        this.onAdd = onAdd;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("添加朋友");
        name.setPromptText("用户名");
        name.getStyleClass().add("lookup-field");
        name.setOnAction(event -> search());
        name.textProperty().addListener((value, oldText, text) -> {
            if (!editing && !text.trim().equals(shown)) {
                clearResult();
            }
        });
        Button search = new Button("搜索");
        search.getStyleClass().add("lookup-go");
        search.setOnAction(event -> search());
        HBox bar = new HBox(8, name, search);
        bar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        result.setFillWidth(true);
        VBox root = new VBox(12, bar, result);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("add-window");
        stage.setScene(Styles.scene(root, 440, 520));
        stage.setMinWidth(360);
        stage.setMinHeight(420);
    }

    public void show() {
        editing = true;
        name.clear();
        editing = false;
        clearResult();
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
        name.requestFocus();
    }

    public void close() {
        stage.close();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void showLookup(String status, String username, String color, Avatar avatar) {
        if ("missing".equals(status)) {
            showLine("该用户不存在");
            return;
        }
        if ("self".equals(status)) {
            showLine("不能添加自己");
            return;
        }
        String action = switch (status) {
            case "friend" -> "已是好友";
            case "outgoing" -> "已发送";
            case "incoming" -> "同意";
            default -> "添加";
        };
        boolean enabled = "incoming".equals(status) || "none".equals(status);
        showPerson(username, color, avatar, action, enabled);
    }

    public void showFailure(String message) {
        if ("该用户不存在".equals(message) || "不能添加自己".equals(message)) {
            showLine(message);
            return;
        }
        if ("已是好友".equals(message) && !shown.isEmpty()) {
            showPerson(shown, currentColor, currentAvatar, "已是好友", false);
            return;
        }
        if ("已发送过申请".equals(message) && !shown.isEmpty()) {
            showPerson(shown, currentColor, currentAvatar, "已发送", false);
            return;
        }
        showLine(message == null || message.isEmpty() ? "该用户不存在" : message);
    }

    private void search() {
        String query = name.getText() == null ? "" : name.getText().trim();
        if (query.isEmpty()) {
            clearResult();
            return;
        }
        onSearch.accept(query);
    }

    private void showLine(String text) {
        shown = name.getText() == null ? "" : name.getText().trim();
        currentColor = "";
        currentAvatar = Avatar.NONE;
        Label line = new Label(text);
        line.getStyleClass().add("add-hint");
        line.setWrapText(true);
        result.getChildren().setAll(line);
    }

    private void showPerson(String username, String color, Avatar avatar, String action, boolean enabled) {
        shown = username == null ? "" : username;
        currentColor = color == null ? "" : color;
        currentAvatar = avatar == null ? Avatar.NONE : avatar;
        Portrait portrait = new Portrait(shown, currentColor, currentAvatar, 40);
        portrait.hideDot();
        Label label = new Label(shown);
        label.getStyleClass().add("row-name");
        label.setTextOverrun(OverrunStyle.ELLIPSIS);
        label.setMinWidth(0);
        label.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        Button button = new Button(action);
        button.getStyleClass().add("add-action");
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setDisable(!enabled);
        button.setOnAction(event -> onAdd.accept(shown));
        HBox row = new HBox(10, portrait, label, button);
        row.setAlignment(Pos.CENTER_LEFT);
        result.getChildren().setAll(row);
    }

    private void clearResult() {
        shown = "";
        currentColor = "";
        currentAvatar = Avatar.NONE;
        result.getChildren().clear();
    }
}
