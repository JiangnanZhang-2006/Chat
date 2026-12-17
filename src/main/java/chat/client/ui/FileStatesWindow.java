package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import chat.protocol.ChatTexts;

import java.util.List;

public final class FileStatesWindow {
    private final Stage stage = new Stage();
    private final VBox rows = new VBox(8);
    private long openedAt;

    public FileStatesWindow(Window owner) {
        stage.initModality(Modality.NONE);
        if (owner != null) {
            stage.initOwner(owner);
        }
        rows.setPadding(new Insets(16));
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        stage.setScene(Styles.scene(new StackPane(scroll), 320, 280));
        stage.setMinWidth(260);
        stage.setMinHeight(160);
        stage.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                stage.close();
                event.consume();
            }
        });
        stage.focusedProperty().addListener((obs, was, focused) -> {
            if (!focused && System.nanoTime() - openedAt > 300_000_000L) {
                stage.close();
            }
        });
    }

    public void show(String filename, List<String> people, List<String> statuses) {
        rows.getChildren().clear();
        int count = 0;
        if (people != null && statuses != null) {
            count = Math.min(people.size(), statuses.size());
        }
        for (int index = 0; index < count; index++) {
            Label name = new Label(people.get(index));
            name.getStyleClass().add("peer-name");
            Label status = new Label(ChatTexts.fileState(statuses.get(index)));
            status.getStyleClass().add("meta");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(8, name, gap, status);
            row.setAlignment(Pos.CENTER_LEFT);
            rows.getChildren().add(row);
        }
        String title = filename == null || filename.isEmpty() ? "文件" : filename;
        stage.setTitle(title);
        openedAt = System.nanoTime();
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
        stage.requestFocus();
    }

    public void close() {
        stage.close();
    }
}
