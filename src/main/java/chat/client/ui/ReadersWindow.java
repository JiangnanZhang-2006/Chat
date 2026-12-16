package chat.client.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

public final class ReadersWindow {
    private final Stage stage = new Stage();
    private final VBox readBox = new VBox(4);
    private final VBox unreadBox = new VBox(4);
    private final Button ding = new Button("钉一下");
    private final Label hint = new Label();
    private Runnable onDing = () -> {
    };
    private String messageId = "";
    private boolean waiting;

    public ReadersWindow(Window owner) {
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("已读");
        ding.getStyleClass().add("primary");
        ding.setOnAction(event -> remind());
        hint.getStyleClass().add("add-hint");
        hint.setWrapText(true);
        hint.setVisible(false);
        hint.setManaged(false);
        HBox columns = new HBox(16, column("已读", readBox), column("未读", unreadBox));
        HBox.setHgrow(columns, Priority.ALWAYS);
        VBox root = new VBox(12, columns, ding, hint);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("add-window");
        stage.setScene(Styles.scene(root, 420, 420));
        stage.setMinWidth(360);
        stage.setMinHeight(320);
    }

    public void show(String id, List<String> read, List<String> unread, boolean allowDing, Runnable dingAction) {
        messageId = id == null ? "" : id;
        waiting = false;
        fill(readBox, read);
        fill(unreadBox, unread);
        onDing = dingAction == null ? () -> {
        } : dingAction;
        boolean showDing = allowDing && unread != null && !unread.isEmpty();
        ding.setText("钉一下");
        ding.setDisable(false);
        ding.setVisible(showDing);
        ding.setManaged(showDing);
        hideHint();
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
    }

    public void close() {
        stage.close();
    }

    public void reminded(String id, int count) {
        if (id == null || !id.equals(messageId)) {
            return;
        }
        waiting = false;
        ding.setVisible(true);
        ding.setManaged(true);
        ding.setDisable(true);
        if (count <= 0) {
            ding.setText("没有未读的人");
            hideHint();
            return;
        }
        ding.setText("已提醒");
        showHint("未读的人会看到「提醒你查看」");
    }

    public void dingFailed() {
        if (!waiting) {
            return;
        }
        waiting = false;
        ding.setDisable(false);
        ding.setText("钉一下");
        hideHint();
    }

    private void remind() {
        if (ding.isDisabled()) {
            return;
        }
        waiting = true;
        ding.setDisable(true);
        ding.setText("已提醒");
        showHint("未读的人会看到「提醒你查看」");
        onDing.run();
    }

    private void showHint(String text) {
        hint.setText(text);
        hint.setVisible(true);
        hint.setManaged(true);
    }

    private void hideHint() {
        hint.setVisible(false);
        hint.setManaged(false);
    }

    private static VBox column(String title, VBox names) {
        Label heading = new Label(title);
        heading.getStyleClass().add("account-section");
        ScrollPane scroll = new ScrollPane(names);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        scroll.setPrefHeight(280);
        VBox box = new VBox(8, heading, scroll);
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setFillWidth(true);
        return box;
    }

    private static void fill(VBox box, List<String> names) {
        box.getChildren().clear();
        if (names == null || names.isEmpty()) {
            Label empty = new Label("无");
            empty.getStyleClass().add("add-hint");
            box.getChildren().add(empty);
            return;
        }
        for (String name : names) {
            Label label = new Label(name);
            label.getStyleClass().add("row-name");
            box.getChildren().add(label);
        }
    }
}
