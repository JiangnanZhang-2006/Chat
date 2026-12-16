package chat.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import chat.protocol.Msg;
import chat.protocol.Wire;
import chat.server.db.Database;
import chat.server.db.GroupDatabase;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OfflineServerTest {
    @TempDir
    Path data;

    @Test
    void repeatedLoginFailuresAreLimitedAcrossConnections() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        assertEquals(Database.RegisterStatus.CREATED, database.register("Original", "trial-only"));
        assertEquals(Database.RegisterStatus.CREATED, database.register("Other", "trial-only"));
        try (TestServer service = new TestServer(database); Peer one = service.connect(); Peer two = service.connect()) {
            for (int attempt = 0; attempt < 5; attempt++) {
                one.send(Msg.of("login").put("username", "original").put("password", "wrong"));
                assertFalse(one.until("login_result").bool("ok"));
            }
            two.send(Msg.of("login").put("username", "Original").put("password", "trial-only"));
            assertFalse(two.until("login_result").bool("ok"));
            two.login("Other");
        }
    }

    @Test
    void onlineEntryPointRejectsPlainTcp() {
        assertThrows(IllegalArgumentException.class, () -> ServerMain.main(new String[0]));
    }

    @Test
    void connectionsAboveConfiguredLimitAreClosed() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        String property = "chat.server.maxConnections";
        String before = System.setProperty(property, "1");
        try (TestServer service = new TestServer(database); Peer accepted = service.connect();
             Socket excess = new Socket("127.0.0.1", service.server.getLocalPort())) {
            excess.setSoTimeout(5000);
            assertEquals(-1, excess.getInputStream().read());
            accepted.registerAndLogin("Original");
        } finally {
            if (before == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, before);
            }
        }
    }

    @Test
    void twoClientsCanChatAndReadTheirHistoryAfterRestart() throws Exception {
        Database offline = Database.offline(data);
        offline.initSchema();
        try (TestServer service = new TestServer(offline);
             Peer one = service.connect();
             Peer two = service.connect()) {
            one.registerAndLogin("演示甲");
            two.registerAndLogin("演示乙");

            one.send(Msg.of("add_friend").put("username", "演示乙"));
            two.until("friend_request");
            two.send(Msg.of("accept").put("username", "演示甲"));
            assertTrue(two.until("accept_result").bool("ok"));

            one.send(Msg.of("chat").put("to", "演示乙").put("text", "离线消息").put("id", "offline-message"));
            assertEquals("offline-message", one.until("chat_ack").str("id"));
            assertEquals("离线消息", two.until("chat").str("text"));
        }

        Database restarted = Database.offline(data);
        restarted.initSchema();
        try (TestServer service = new TestServer(restarted); Peer two = service.connect()) {
            two.login("演示乙");
            two.send(Msg.of("history").put("username", "演示甲"));
            assertTrue(two.until("history_result").messages().stream()
                    .anyMatch(message -> "offline-message".equals(message.id())));
        }
        assertEquals(Database.RegisterStatus.TAKEN, restarted.register("演示甲", "different"));
        GroupDatabase groups = new GroupDatabase(restarted);
        groups.create("group", "演示甲", "本地群聊", 10);
        groups.join("group", "演示乙", 11);
        groups.insertLine("group-line", "group", "演示甲", 12, "text", "群聊消息", null);
        assertEquals("group-line", groups.history("group", "演示乙").getFirst().id());
    }

    private static final class TestServer implements AutoCloseable {
        private final ServerSocket server;
        private final FutureTask<Void> worker;

        private TestServer(Database database) throws IOException {
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            worker = new FutureTask<>(() -> {
                try {
                    ServerMain.serve(server, database, "test-token");
                } catch (IOException ex) {
                    if (!server.isClosed()) {
                        throw ex;
                    }
                }
                return null;
            });
            Thread.startVirtualThread(worker);
        }

        private Peer connect() throws IOException {
            Peer peer = new Peer(server.getLocalPort());
            peer.send(Msg.of("local_auth").put("token", "test-token"));
            peer.until("local_ready");
            return peer;
        }

        @Override
        public void close() throws Exception {
            server.close();
            try {
                worker.get(5, TimeUnit.SECONDS);
            } catch (ExecutionException ex) {
                throw new AssertionError(ex.getCause());
            }
        }
    }

    private static final class Peer implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader reader;

        private Peer(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(5000);
            reader = Wire.reader(socket.getInputStream());
        }

        private void registerAndLogin(String username) throws IOException {
            send(Msg.of("register").put("username", username).put("password", "trial-only"));
            assertTrue(until("register_result").bool("ok"));
            login(username);
        }

        private void login(String username) throws IOException {
            send(Msg.of("login").put("username", username).put("password", "trial-only"));
            assertTrue(until("login_result").bool("ok"));
        }

        private void send(Msg msg) throws IOException {
            Wire.send(socket.getOutputStream(), msg);
        }

        private Msg until(String type) throws IOException {
            for (Msg msg; (msg = Wire.read(reader)) != null; ) {
                if (type.equals(msg.type())) {
                    return msg;
                }
            }
            throw new AssertionError("未收到 " + type);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
