package chat.client;

import javafx.application.Application;
import javafx.stage.Stage;
import chat.client.ui.ClientUi;
import chat.client.update.DesktopUpdates;

public class ClientApp extends Application {
    @Override
    public void start(Stage stage) {
        new ClientUi(stage).open();
        MacReopen.install();
        DesktopUpdates.check();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
