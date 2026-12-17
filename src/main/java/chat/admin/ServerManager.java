package chat.admin;

import javafx.application.Application;

public final class ServerManager {
    private ServerManager() {}

    public static void main(String[] args) {
        Application.launch(ManagerWindow.class, args);
    }
}
