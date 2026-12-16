package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Consumer;

public final class InviteGroupWindow {
    private final Stage stage = new Stage();
    private final VBox list = new VBox(6);
    private final Consumer<String> onPick;

    public InviteGroupWindow(Window owner, Consumer<String> onPick) {
        this.onPick = onPick;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("邀请");
        list.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox root = new VBox(scroll);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("add-window");
        stage.setScene(Styles.scene(root, 360, 460));
        stage.setMinWidth(300);
        stage.setMinHeight(320);
    }

    public void show(List<String> friends) {
        list.getChildren().clear();
        if (friends == null || friends.isEmpty()) {
            Label empty = new Label("没有可邀请的好友");
            empty.getStyleClass().add("add-hint");
            list.getChildren().add(empty);
        } else {
            for (String username : friends) {
                Button row = new Button(username);
                row.setMaxWidth(Double.MAX_VALUE);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("session-row");
                row.setOnAction(event -> onPick.accept(username));
                list.getChildren().add(row);
            }
        }
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
    }

    public void close() {
        stage.close();
    }
}
