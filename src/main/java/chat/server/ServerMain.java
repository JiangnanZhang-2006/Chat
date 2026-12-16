package chat.server;

import chat.launch.LocalState;
import chat.protocol.Wire;
import chat.server.db.Database;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class ServerMain {
    private static final long IDLE_NANOS = Duration.ofMinutes(2).toNanos();

    private ServerMain() {
    }

    public static void main(String[] args) throws Exception {
        Database database;
        try {
            database = Database.open();
            database.initSchema();
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
            System.exit(1);
            return;
        }
        try (ServerSocket server = args.length == 0 ? new ServerSocket(Wire.PORT) : tlsListener(args)) {
            serve(server, database, null);
        }
    }

    private static ServerSocket tlsListener(String[] args) throws Exception {
        if (args.length != 2 || !"--tls".equals(args[0])) {
            throw new IllegalArgumentException("用法：chat.server.ServerMain --tls <PKCS12 密钥库路径>");
        }
        String configuredPassword = System.getenv("CHAT_TLS_KEYSTORE_PASSWORD");
        if (configuredPassword == null || configuredPassword.isEmpty()) {
            throw new IllegalArgumentException("请设置 CHAT_TLS_KEYSTORE_PASSWORD");
        }
        char[] password = configuredPassword.toCharArray();
        try {
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(Path.of(args[1]))) {
                keys.load(input, password);
            }
            KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(keys, password);
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(factory.getKeyManagers(), null, null);
            return tls.getServerSocketFactory().createServerSocket(Integer.getInteger("chat.tls.port", Wire.PORT), 50,
                    InetAddress.getByName(LocalState.LOOPBACK));
        } finally {
            Arrays.fill(password, (char) 0);
        }
    }

    static void serve(ServerSocket server, Database database, String localToken) throws IOException {
        serve(server, database, localToken, () -> false);
    }

    static void serve(ServerSocket server, Database database, String localToken, BooleanSupplier stopWhenIdle)
            throws IOException {
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, task -> {
            Thread thread = new Thread(task, "chat-ping");
            thread.setDaemon(true);
            return thread;
        });
        OnlineTable online = new OnlineTable();
        FileHub files = new FileHub(online);
        Router router = new Router(database, online, files, scheduler);
        files.setLog(router::onFileStatus);
        AtomicInteger active = new AtomicInteger();
        long lastAccepted = System.nanoTime();
        if (localToken != null) {
            server.setSoTimeout(1000);
        }
        try {
            while (true) {
                Socket socket;
                try {
                    socket = server.accept();
                } catch (SocketTimeoutException ex) {
                    if (active.get() == 0 && (stopWhenIdle.getAsBoolean()
                            || System.nanoTime() - lastAccepted >= IDLE_NANOS)) {
                        return;
                    }
                    continue;
                }
                lastAccepted = System.nanoTime();
                active.incrementAndGet();
                Thread.startVirtualThread(() -> {
                    try {
                        new ConnectionWorker(socket, router, localToken).run();
                    } finally {
                        active.decrementAndGet();
                    }
                });
            }
        } finally {
            scheduler.shutdownNow();
        }
    }
}
