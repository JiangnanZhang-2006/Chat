package chat.client.ui;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SaveDirectoryPrompt {
    private final String filename;
    private final long length;
    private final AtomicBoolean valid;
    private Stage stage;
    private boolean keepChoice;

    public SaveDirectoryPrompt(String filename, long length, AtomicBoolean valid) {
        this.filename = filename;
        this.length = length;
        this.valid = valid;
    }

    public File choose(Window owner) {
        stage = new Stage();
        stage.initModality(Modality.NONE);
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle("选择保存目录");
        Label label = new Label(filename + "（" + length + " 字节）");
        VBox box = new VBox(label);
        box.setPadding(new Insets(16));
        stage.setScene(new Scene(box, 360, 120));
        stage.setOnCloseRequest(event -> {
            if (!keepChoice) {
                valid.set(false);
            }
        });
        stage.show();
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("选择保存目录");
        File directory = chooser.showDialog(stage);
        if (!valid.get() || directory == null) {
            closeStage();
            return null;
        }
        keepChoice = true;
        closeStage();
        return directory;
    }

    public void close() {
        valid.set(false);
        keepChoice = false;
        closeStage();
    }

    private void closeStage() {
        if (stage != null && stage.isShowing()) {
            stage.close();
        }
    }
}
