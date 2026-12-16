package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.function.Consumer;

public final class CreateGroupWindow {
    private final Stage stage = new Stage();
    private final TextField name = new TextField();
    private final Consumer<String> onCreate;

    public CreateGroupWindow(Window owner, Consumer<String> onCreate) {
        this.onCreate = onCreate;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("发起群聊");
        name.setPromptText("群名");
        name.getStyleClass().add("lookup-field");
        name.setOnAction(event -> submit());
        Button create = new Button("创建");
        create.getStyleClass().add("lookup-go");
        create.setOnAction(event -> submit());
        HBox bar = new HBox(8, name, create);
        bar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        VBox root = new VBox(bar);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("add-window");
        stage.setScene(Styles.scene(root, 420, 140));
        stage.setMinWidth(320);
        stage.setMinHeight(140);
    }

    public void show() {
        name.clear();
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
        name.requestFocus();
    }

    public void close() {
        stage.close();
    }

    private void submit() {
        String value = name.getText() == null ? "" : name.getText().trim();
        if (value.isEmpty()) {
            return;
        }
        onCreate.accept(value);
        stage.close();
    }
}
