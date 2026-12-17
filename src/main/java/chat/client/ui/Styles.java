package chat.client.ui;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.stage.Stage;

public final class Styles {
    private static final Image WINDOW_ICON = new Image(
            Styles.class.getResource("/icons/chat.png").toExternalForm(), 128, 128, true, true);

    private Styles() {
    }

    public static Scene scene(Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(Styles.class.getResource("/app.css").toExternalForm());
        Theme.install(scene);
        Motion.install(scene);
        scene.windowProperty().addListener((observable, previous, window) -> {
            if (window instanceof Stage stage && stage.getIcons().isEmpty()) {
                stage.getIcons().add(WINDOW_ICON);
            }
        });
        return scene;
    }

    public static void animate(Alert alert) {
        alert.getDialogPane().sceneProperty().subscribe(scene -> {
            if (scene != null) {
                Motion.install(scene);
            }
        });
    }
}
