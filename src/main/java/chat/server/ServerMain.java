package chat.server;

import chat.launch.LocalState;
import chat.protocol.Wire;
import chat.server.db.Database;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class ServerMain {
    public static final String MANAGED_READY = "Chat server ready for manager";
    private static final long IDLE_NANOS = Duration.ofMinutes(2).toNanos();

    private ServerMain() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--init-db".equals(args[0])) {
            Database.open(true).initSchema();
            return;
        }
        boolean managed = args.length == 3 && "--managed".equals(args[2]);
        if ((!managed && args.length != 2) || !"--tls".equals(args[0])) {
            throw new IllegalArgumentException("用法：chat.server.ServerMain --tls <PKCS12 密钥库路径> 或 --init-db");
        }
        Database database = Database.open(false);
        if (managed) {
            waitForDatabase(database::requireCurrentSchema, Duration.ofSeconds(14), Duration.ofMillis(500));
        } else {
            database.requireCurrentSchema();
        }
        try (ServerSocket server = tlsListener(Path.of(args[1]))) {
            database.recoverInterruptedTransfers();
            if (managed) {
                Thread.startVirtualThread(() -> waitForManager(System.in, server));
                System.out.println(MANAGED_READY);
            }
            try {
                serve(server, database, null);
            } catch (IOException ex) {
                if (!managed || !server.isClosed()) {
                    throw ex;
                }
            }
        }
    }

    @FunctionalInterface
    interface SchemaCheck {
        void run() throws SQLException;
    }

    static void waitForDatabase(SchemaCheck check, Duration timeout, Duration interval)
            throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            try {
                check.run();
                return;
            } catch (SQLException ex) {
                // WSL's Windows-side forwarding may come up after mysql.service reports active.
                String state = ex.getSQLState();
                if (state == null || !state.startsWith("08") || System.nanoTime() - deadline >= 0) {
                    throw ex;
                }
                Thread.sleep(interval);
            }
        }
    }

    static void waitForManager(InputStream commands, ServerSocket server) {
        try {
            var reader = new BufferedReader(new InputStreamReader(commands, StandardCharsets.US_ASCII));
            for (String line; (line = reader.readLine()) != null; ) {
                if ("stop".equals(line)) {
                    break;
                }
            }
        } catch (IOException ignored) {
            // Losing the private control pipe has the same effect as closing the manager.
        } finally {
            try {
                server.close();
            } catch (IOException ignored) {
                // The server socket may already be closed.
            }
        }
    }

    private static ServerSocket tlsListener(Path keyStore) throws Exception {
        String configuredPassword = System.getenv("CHAT_TLS_KEYSTORE_PASSWORD");
        if (configuredPassword == null || configuredPassword.isEmpty()) {
            throw new IllegalArgumentException("请设置 CHAT_TLS_KEYSTORE_PASSWORD");
        }
        char[] password = configuredPassword.toCharArray();
        try {
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(keyStore)) {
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
        int maxConnections = Integer.getInteger("chat.server.maxConnections", 128);
        if (maxConnections < 1) {
            throw new IllegalArgumentException("chat.server.maxConnections 须大于 0");
        }
        var scheduler = new ScheduledThreadPoolExecutor(2, task -> {
            Thread thread = new Thread(task, "chat-ping");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.setRemoveOnCancelPolicy(true);
        var loginTimeouts = new ScheduledThreadPoolExecutor(1, Thread.ofVirtual().name("chat-login-timeout").factory());
        loginTimeouts.setRemoveOnCancelPolicy(true);
        OnlineTable online = new OnlineTable();
        FileHub files = new FileHub(online, scheduler);
        Router router = new Router(database, online, files, scheduler);
        files.setLog(router::onFileStatus);
        var clients = ConcurrentHashMap.<Socket>newKeySet();
        var workers = Executors.newVirtualThreadPerTaskExecutor();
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
                    if (clients.isEmpty() && (stopWhenIdle.getAsBoolean()
                            || System.nanoTime() - lastAccepted >= IDLE_NANOS)) {
                        return;
                    }
                    continue;
                }
                if (clients.size() >= maxConnections) {
                    ConnectionWorker.closeSocket(socket);
                    continue;
                }
                lastAccepted = System.nanoTime();
                clients.add(socket);
                workers.execute(() -> {
                    try {
                        new ConnectionWorker(socket, router, localToken, loginTimeouts).run();
                    } finally {
                        clients.remove(socket);
                    }
                });
            }
        } finally {
            workers.shutdown();
            clients.forEach(ConnectionWorker::closeSocket);
            try {
                if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                    workers.shutdownNow();
                }
            } catch (InterruptedException ex) {
                workers.shutdownNow();
                Thread.currentThread().interrupt();
            } finally {
                scheduler.shutdownNow();
                loginTimeouts.shutdownNow();
            }
        }
    }
}
