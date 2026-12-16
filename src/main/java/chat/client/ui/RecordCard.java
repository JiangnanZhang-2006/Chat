package chat.client.ui;

import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import chat.protocol.Transcript;

public final class RecordCard {
    private RecordCard() {
    }

    public static VBox node(Transcript transcript, Runnable onOpen) {
        VBox card = new VBox(4);
        card.setFillWidth(true);
        card.getStyleClass().add("record-card");
        Label title = new Label("聊天记录");
        title.getStyleClass().add("record-title");
        card.getChildren().add(title);
        if (transcript != null) {
            for (String line : transcript.previews(3)) {
                Label row = new Label(line);
                row.getStyleClass().add("record-line");
                row.setTextOverrun(OverrunStyle.ELLIPSIS);
                row.setMaxWidth(240);
                row.setAlignment(Pos.CENTER_LEFT);
                card.getChildren().add(row);
            }
        }
        card.setCursor(Cursor.HAND);
        card.setOnMouseClicked(event -> open(event, onOpen));
        return card;
    }

    private static void open(MouseEvent event, Runnable onOpen) {
        if (onOpen == null || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
            return;
        }
        event.consume();
        onOpen.run();
    }
}
