package chat.client.ui;

import javafx.scene.Parent;
import javafx.scene.Scene;

public final class Styles {
    private Styles() {
    }

    public static Scene scene(Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(Styles.class.getResource("/app.css").toExternalForm());
        Theme.install(scene);
        return scene;
    }
}
