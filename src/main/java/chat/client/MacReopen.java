package chat.client;

import chat.client.ui.ClientUi;
import chat.client.update.DesktopUpdates;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.ref.WeakReference;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

final class MacReopen {
    private static final Object TRACKED = new Object();
    private static WeakReference<Stage> lastFocused = new WeakReference<>(null);

    private MacReopen() {
    }

    static void install() {
        if (!System.getProperty("os.name").startsWith("Mac")) {
            return;
        }
        try {
            Path application = Path.of(MacReopen.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path bridge = application.resolveSibling("libchat-reopen.dylib");
            if (Files.isRegularFile(bridge)) {
                System.load(bridge.toString());
                Window.getWindows().forEach(MacReopen::track);
                Window.getWindows().addListener((ListChangeListener<Window>) change -> {
                    while (change.next()) {
                        change.getAddedSubList().forEach(MacReopen::track);
                    }
                });
                attach();
            }
        } catch (URISyntaxException ex) {
            throw new IllegalStateException("无法定位 macOS 应用", ex);
        }
    }

    private static native void attach();

    private static void track(Window window) {
        if (window instanceof Stage stage && stage.getOwner() == null
                && stage.getProperties().putIfAbsent(TRACKED, Boolean.TRUE) == null) {
            if (stage.isFocused()) {
                lastFocused = new WeakReference<>(stage);
            }
            stage.focusedProperty().addListener((property, previous, focused) -> {
                if (focused) {
                    lastFocused = new WeakReference<>(stage);
                }
            });
        }
    }

    // Called by AppKit; keep all stage access on the JavaFX application thread.
    private static void handleReopen(boolean openNew) {
        Platform.runLater(() -> {
            if (DesktopUpdates.installing()) {
                return;
            }
            var windows = Window.getWindows().stream()
                    .filter(window -> window instanceof Stage stage && stage.getOwner() == null)
                    .map(Stage.class::cast)
                    .toList();
            if (windows.isEmpty() || (openNew && windows.stream().anyMatch(stage -> !stage.isIconified()))) {
                new ClientUi(new Stage()).open();
                return;
            }
            Stage stage = lastFocused.get();
            if (stage == null || !windows.contains(stage)) {
                stage = windows.getLast();
            }
            stage.setIconified(false);
            stage.toFront();
            stage.requestFocus();
        });
    }
}
