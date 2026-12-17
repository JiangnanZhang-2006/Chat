package chat.client.ui;

import javafx.scene.control.Alert;

import java.util.Set;

public final class Alerts {
    private static final Set<String> SUCCESS = Set.of("注册成功");

    private Alerts() {
    }

    public static void show(String message) {
        if (message == null || message.isEmpty()) {
            return;
        }
        boolean success = SUCCESS.contains(message);
        Alert alert = new Alert(success ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING);
        alert.setTitle(success ? "提示" : "警告");
        alert.setHeaderText(null);
        alert.setContentText(message);
        Styles.animate(alert);
        alert.showAndWait();
    }
}
