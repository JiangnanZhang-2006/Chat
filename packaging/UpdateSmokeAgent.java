import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class UpdateSmokeAgent {
    public static void premain(String ignored) {
        if (System.getProperty("sun.java.command", "").startsWith("chat.server.LocalServer")) {
            return;
        }
        Path trial = Path.of(System.getProperty("chat.ota.smoke"));
        String role = System.getProperty("chat.ota.role");
        Thread.startVirtualThread(() -> {
            try {
                while (true) {
                    CountDownLatch sampled = new CountDownLatch(1);
                    try {
                        Platform.runLater(() -> {
                            try {
                                sample(trial, role);
                            } catch (Exception ex) {
                                ex.printStackTrace();
                            } finally {
                                sampled.countDown();
                            }
                        });
                        sampled.await(2, TimeUnit.SECONDS);
                    } catch (IllegalStateException starting) {
                        // The launcher has not started JavaFX yet.
                    }
                    Thread.sleep(125);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static void sample(Path trial, String role) throws Exception {
        var windows = Window.getWindows().stream()
                .filter(window -> window instanceof Stage stage && stage.getOwner() == null)
                .map(Stage.class::cast).toList();
        if (windows.isEmpty()) {
            return;
        }
        String version = System.getProperty("chat.update.version");
        Files.writeString(trial.resolve("windows-" + role), windows.size() + " " + version);
        if (Files.exists(trial.resolve("close-other"))) {
            if ("second".equals(role)) {
                Platform.exit();
                return;
            }
            if (windows.size() > 1) {
                Stage other = windows.getLast();
                other.fireEvent(new WindowEvent(other, WindowEvent.WINDOW_CLOSE_REQUEST));
            }
        }
        if (!"first".equals(role)) {
            return;
        }
        for (Window window : java.util.List.copyOf(Window.getWindows())) {
            if (window.getScene() != null && window.getScene().getRoot() instanceof DialogPane dialog) {
                for (var type : dialog.getButtonTypes()) {
                    if (dialog.lookupButton(type) instanceof Button button) {
                        String text = button.getText();
                        if ("继续安装".equals(text)) {
                            Files.writeString(trial.resolve("waiting-for-windows"), "yes");
                            if (Files.exists(trial.resolve("continue"))) {
                                button.fire();
                            }
                            return;
                        }
                        if ("更新并重启".equals(text) && Files.exists(trial.resolve("accept"))) {
                            button.fire();
                            return;
                        }
                    }
                }
            }
        }
    }
}
