package qq.client;

import javafx.application.Application;
import javafx.stage.Stage;
import qq.client.ui.ClientUi;

public class ClientApp extends Application {
    @Override
    public void start(Stage stage) {
        new ClientUi(stage).open();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
