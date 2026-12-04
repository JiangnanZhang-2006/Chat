package qq.server;

import qq.protocol.Wire;
import qq.server.db.Database;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;

public final class ServerMain {
    private ServerMain() {
    }

    public static void main(String[] args) {
        Database database;
        try {
            database = Database.open();
            database.initSchema();
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
            return;
        }
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, daemonFactory());
        OnlineTable online = new OnlineTable();
        FileHub files = new FileHub(online);
        Router router = new Router(database, online, files, scheduler);
        files.setLog(router::onFileStatus);
        try (ServerSocket serverSocket = new ServerSocket(Wire.PORT)) {
            while (true) {
                Socket socket = serverSocket.accept();
                Thread thread = new Thread(new ConnectionWorker(socket, router), "qq-conn");
                thread.start();
            }
        } catch (IOException ex) {
            String text = ex.getMessage();
            if (text == null || text.isBlank()) {
                text = ex.toString();
            }
            System.err.println(text);
        }
    }

    private static ThreadFactory daemonFactory() {
        return runnable -> {
            Thread thread = new Thread(runnable, "qq-ping");
            thread.setDaemon(true);
            return thread;
        };
    }
}
