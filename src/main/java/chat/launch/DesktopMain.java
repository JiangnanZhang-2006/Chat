package chat.launch;

import chat.client.ClientApp;
import chat.client.update.DesktopUpdates;

public final class DesktopMain {
    private DesktopMain() {
    }

    public static void main(String[] args) {
        if (DesktopUpdates.enter()) {
            try {
                ClientApp.main(args);
            } finally {
                DesktopUpdates.leave();
            }
        }
    }
}
