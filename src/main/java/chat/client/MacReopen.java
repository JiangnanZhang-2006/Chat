package chat.client;

import chat.client.ui.ClientUi;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

final class MacReopen {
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
                attach();
            }
        } catch (URISyntaxException ex) {
            throw new IllegalStateException("无法定位 macOS 应用", ex);
        }
    }

    private static native void attach();

    // Called by the macOS bridge on an application reopen event.
    private static void openLoginWindow() {
        Platform.runLater(() -> new ClientUi(new Stage()).open());
    }
}
