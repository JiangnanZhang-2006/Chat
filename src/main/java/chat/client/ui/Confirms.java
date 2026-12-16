package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class Confirms {
    private Confirms() {
    }

    public static boolean ask(Window owner, String message, String action) {
        if (owner == null || message == null || message.isEmpty()) {
            return false;
        }
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("确认");
        stage.setResizable(false);
        Label text = new Label(message);
        text.setWrapText(true);
        text.setAlignment(Pos.CENTER);
        text.setMaxWidth(Double.MAX_VALUE);
        Button cancel = new Button("取消");
        Button ok = new Button(action);
        ok.getStyleClass().add("confirm-action");
        boolean[] accepted = {false};
        cancel.setOnAction(event -> stage.close());
        ok.setOnAction(event -> {
            accepted[0] = true;
            stage.close();
        });
        HBox buttons = new HBox(8, cancel, ok);
        buttons.setAlignment(Pos.CENTER);
        VBox root = new VBox(16, text, buttons);
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("add-window");
        stage.setScene(Styles.scene(root, 320, 148));
        stage.showAndWait();
        return accepted[0];
    }
}
