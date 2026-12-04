package qq.client.ui;

import javafx.scene.control.Alert;

import java.util.Set;

public final class Alerts {
    private static final Set<String> SUCCESS = Set.of(
            "注册成功",
            "申请已发送",
            "已成为好友",
            "对方已同意");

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
        alert.showAndWait();
    }
}
