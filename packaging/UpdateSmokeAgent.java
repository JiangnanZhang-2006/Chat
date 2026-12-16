import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

public final class UpdateSmokeAgent {
    private static Window updateOwner;

    public static final class TestPreferences implements PreferencesFactory {
        private final Preferences root = new Node(null, "");

        @Override
        public Preferences systemRoot() {
            return root;
        }

        @Override
        public Preferences userRoot() {
            return root;
        }
    }

    private static final class Node extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<>();
        private final Map<String, Node> children = new HashMap<>();

        Node(Node parent, String name) {
            super(parent, name);
        }

        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { ((Node) parent()).children.remove(name()); }
        @Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
        @Override protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }
        @Override protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, child -> new Node(this, child));
        }
        @Override protected void syncSpi() {}
        @Override protected void flushSpi() {}
    }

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
                windows.stream().filter(window -> window != updateOwner).findFirst()
                        .ifPresent(other -> other.fireEvent(new WindowEvent(other, WindowEvent.WINDOW_CLOSE_REQUEST)));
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
                            updateOwner = ((Stage) window).getOwner();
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
