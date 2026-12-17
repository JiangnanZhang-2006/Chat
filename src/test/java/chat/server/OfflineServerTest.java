package chat.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import chat.client.Endpoint;
import chat.client.FilePump;
import chat.launch.LocalState;
import chat.protocol.Msg;
import chat.protocol.ChatRecord;
import chat.protocol.GroupLine;
import chat.protocol.HistoryPage;
import chat.protocol.Quote;
import chat.protocol.Wire;
import chat.server.db.Database;
import chat.server.db.GroupDatabase;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OfflineServerTest {
    @TempDir
    Path data;

    @Test
    void privatePagesUseATieBreakingCursorAndEnforceQuoteVisibility() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        database.register("Alice", "trial-only");
        database.register("Bob", "trial-only");
        database.register("Other", "trial-only");
        for (int index = 0; index < 23; index++) {
            database.insert(new ChatRecord("dm-%02d".formatted(index), "Alice", "Bob", 100L, "text",
                    "fixture", "", 0, "", false));
        }
        database.insert(new ChatRecord("other", "Other", "Bob", 100L, "text", "fixture", "", 0, "", false));
        database.hideMessage("Bob", "dm-12");
        try (TestServer service = new TestServer(database); Peer peer = service.connect()) {
            peer.send(Msg.of("login").put("username", "Bob").put("password", "trial-only"));
            assertTrue(peer.until("login_result").bool("historyPages"));
            var latest = page(peer, 1, "Alice", false, HistoryPage.Mode.LATEST, 0, "");
            assertEquals(10, latest.messages().size());
            assertEquals("dm-13", latest.messages().getFirst().id());
            assertEquals("dm-22", latest.messages().getLast().id());
            assertTrue(latest.older());
            var earlier = page(peer, 2, "Alice", false, HistoryPage.Mode.BEFORE, 100, "dm-13");
            assertEquals(2, earlier.ticket());
            assertEquals("dm-02", earlier.messages().getFirst().id());
            assertEquals("dm-11", earlier.messages().getLast().id());
            var oldest = page(peer, 3, "Alice", false, HistoryPage.Mode.BEFORE, 100, "dm-02");
            assertEquals(List.of("dm-00", "dm-01"), oldest.messages().stream().map(ChatRecord::id).toList());
            assertFalse(oldest.older());
            var around = page(peer, 4, "Alice", false, HistoryPage.Mode.AROUND, 0, "dm-08");
            assertTrue(around.found() && around.older() && around.newer());
            assertEquals("dm-08", around.messages().get(5).id());
            assertFalse(page(peer, 5, "Alice", false, HistoryPage.Mode.AROUND, 0, "dm-12").found());
            assertFalse(page(peer, 6, "Alice", false, HistoryPage.Mode.AROUND, 0, "other").found());
        }
    }

    @Test
    void groupPagesPreserveMembershipFileStatusAndUnreadCounts() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        for (String name : List.of("Alice", "Bob", "Other")) {
            database.register(name, "trial-only");
        }
        GroupDatabase groups = new GroupDatabase(database);
        groups.create("room", "Alice", "sample", 10);
        groups.join("room", "Bob", 11);
        groups.join("room", "Other", 12);
        groups.create("restricted", "Alice", "restricted", 10);
        for (int index = 0; index < 12; index++) {
            groups.insertLine("group-%02d".formatted(index), "room", "Alice", 20, "text", "fixture", null);
        }
        groups.markTexts("room", "Bob");
        groups.insertFile("file-visible", "room", "Alice", 30, "sample.txt", 17, List.of("Bob"));
        groups.insertFile("file-other", "room", "Alice", 31, "other.txt", 12, List.of("Other"));
        try (TestServer service = new TestServer(database); Peer bob = service.connect(); Peer alice = service.connect()) {
            bob.login("Bob");
            alice.login("Alice");
            var latest = page(bob, 1, "room", true, HistoryPage.Mode.LATEST, 0, "");
            assertEquals(10, latest.lines().size());
            assertEquals("group-03", latest.lines().getFirst().id());
            assertEquals(1, latest.lines().getFirst().unread());
            GroupLine file = latest.lines().getLast();
            assertEquals("file-visible", file.id());
            assertEquals("sample.txt", file.filename());
            assertEquals(17, file.length());
            assertEquals("waiting", file.fileStatus());
            GroupLine outgoing = page(alice, 1, "room", true, HistoryPage.Mode.AROUND, 0, "file-visible")
                    .lines().stream().filter(line -> "file-visible".equals(line.id())).findFirst().orElseThrow();
            assertEquals(1, outgoing.waiting());
            assertEquals(1, outgoing.pending());
            assertFalse(page(bob, 2, "room", true, HistoryPage.Mode.AROUND, 0, "file-other").found());
            assertFalse(page(bob, 3, "restricted", true, HistoryPage.Mode.LATEST, 0, "").allowed());

            bob.send(Msg.of("group_history").put("groupId", "restricted"));
            bob.send(Msg.of("group_history").put("groupId", "room"));
            Msg history = bob.until("group_history_result");
            assertEquals("room", history.str("groupId"));
            assertEquals(13, history.lines().size());
            assertEquals(latest.lines(), history.lines().subList(3, 13));
            alice.send(Msg.of("group_history").put("groupId", "room"));
            assertEquals(outgoing, alice.until("group_history_result").lines().get(12));
        }
    }

    @Test
    void fullGroupHistoryAndReadReceiptsSpanMultipleBatches() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        database.register("Alice", "trial-only");
        database.register("Bob", "trial-only");
        GroupDatabase groups = new GroupDatabase(database);
        groups.create("room", "Alice", "sample", 1);
        groups.join("room", "Bob", 2);
        groups.join("room", "Late", 266);
        Quote quote = Quote.of("m0", "Alice", "first");
        for (int i = 0; i <= 256; i++) {
            groups.insertLine("m" + i, "room", "Alice", 10 + i, "text", "message", null,
                    i == 256 ? quote : Quote.NONE, "");
        }
        groups.insertLine("hidden", "room", "Bob", 267, "text", "hidden", null);
        groups.hideLine("Bob", "room", "hidden");
        groups.insertLine("targeted", "room", "Alice", 268, "ding", "private", "Late");
        try (TestServer service = new TestServer(database); Peer bob = service.connect(); Peer alice = service.connect()) {
            bob.login("Bob");
            alice.login("Alice");
            bob.send(Msg.of("group_history").put("groupId", "room"));
            var lines = bob.until("group_history_result").lines();
            assertEquals(257, lines.size());
            assertEquals(quote, lines.getLast().quote());
            for (int i = 0; i < lines.size(); i++) {
                assertEquals("m" + i, lines.get(i).id());
                assertEquals(i == 256 ? 2 : 1, lines.get(i).unread());
            }

            bob.send(Msg.of("group_open").put("groupId", "room"));
            var unread = new HashMap<String, Long>();
            for (int i = 0; i < lines.size(); i++) {
                Msg receipt = alice.until("group_receipt");
                assertEquals("room", receipt.str("groupId"));
                assertNull(unread.put(receipt.str("id"), receipt.lng("unread")));
            }
            assertEquals(0L, unread.get("m0"));
            assertEquals(1L, unread.get("m256"));
            assertTrue(groups.markTexts("room", "Bob").isEmpty());
        }
    }

    private static HistoryPage.Reply page(Peer peer, long ticket, String conversation, boolean group,
                                          HistoryPage.Mode mode, long stamp, String anchor) throws IOException {
        peer.send(new HistoryPage.Request(ticket, conversation, group, mode, stamp, anchor).message());
        return HistoryPage.Reply.read(peer.until("history_page_result"));
    }

    @Test
    void smallFileWaitsForReceiverEvenAfterSenderFinished() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        try (TestServer service = new TestServer(database); Peer sender = service.connect();
             Peer receiver = service.connect()) {
            byte[] bytes = {0, 10, -1, 42};
            String transfer = startTransfer(sender, receiver, bytes.length);
            Endpoint endpoint = service.endpoint();
            try (Socket upload = endpoint.open()) {
                Wire.send(upload.getOutputStream(), Msg.of("file_hello").put("username", "Alice")
                        .put("role", "sender").put("transferId", transfer));
                upload.getOutputStream().write(bytes);
                upload.shutdownOutput();
                upload.setSoTimeout(300);
                assertThrows(SocketTimeoutException.class, () -> upload.getInputStream().read());
            }
            Path saved = data.resolve("sample.bin");
            FilePump.receive(endpoint, "Bob", transfer, saved, bytes.length);
            assertArrayEquals(bytes, Files.readAllBytes(saved));
            assertEquals("done", sender.until("file_status").str("status"));
        }
    }

    @Test
    void failedSaveDoesNotReportSuccessfulDeliveryOrOverwriteFile() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        try (TestServer service = new TestServer(database); Peer sender = service.connect();
             Peer receiver = service.connect()) {
            String transfer = startTransfer(sender, receiver, 3);
            Endpoint endpoint = service.endpoint();
            Path source = Files.writeString(data.resolve("source"), "new");
            Path existing = Files.writeString(data.resolve("existing"), "keep");
            FilePump.send(endpoint, "Alice", transfer, source.toFile(), 3);
            FilePump.receive(endpoint, "Bob", transfer, existing, 3);
            assertEquals("failed", sender.until("file_status").str("status"));
            assertEquals("keep", Files.readString(existing));
        }
    }

    @Test
    void truncatedUploadFailsAndRemovesPartialDownload() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        try (TestServer service = new TestServer(database); Peer sender = service.connect();
             Peer receiver = service.connect()) {
            String transfer = startTransfer(sender, receiver, 10);
            Path source = Files.writeString(data.resolve("short"), "abc");
            Path target = data.resolve("download");
            FilePump.send(service.endpoint(), "Alice", transfer, source.toFile(), 10);
            FilePump.receive(service.endpoint(), "Bob", transfer, target, 10);
            assertEquals("failed", sender.until("file_status").str("status"));
            assertFalse(Files.exists(target));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 32769})
    void legacyReceiverCanJoinFirstWithoutSaveConfirmation(int length) throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        try (TestServer service = new TestServer(database); Peer sender = service.connect();
             Peer receiver = service.connect()) {
            String transfer = startTransfer(sender, receiver, length);
            byte[] bytes = new byte[length];
            new java.util.Random(42).nextBytes(bytes);
            Path source = Files.write(data.resolve("source"), bytes);
            try (Socket download = service.endpoint().open()) {
                download.setSoTimeout(5000);
                Wire.send(download.getOutputStream(), Msg.of("file_hello").put("username", "Bob")
                        .put("role", "receiver").put("transferId", transfer));
                FilePump.send(service.endpoint(), "Alice", transfer, source.toFile(), length);
                assertArrayEquals(bytes, download.getInputStream().readAllBytes());
            }
            assertEquals("done", sender.until("file_status").str("status"));
        }
    }

    private static String startTransfer(Peer sender, Peer receiver, long length) throws IOException {
        sender.registerAndLogin("Alice");
        receiver.registerAndLogin("Bob");
        sender.send(Msg.of("add_friend").put("username", "Bob"));
        receiver.until("friend_request");
        receiver.send(Msg.of("accept").put("username", "Alice"));
        sender.until("friend_accepted");
        sender.send(Msg.of("file_offer").put("id", "file-1").put("to", "Bob")
                .put("filename", "sample.bin").put("length", length));
        assertEquals("waiting", sender.until("file_status").str("status"));
        receiver.until("file_incoming");
        receiver.send(Msg.of("file_accept").put("from", "Alice").put("id", "file-1"));
        assertEquals("transferring", sender.until("file_status").str("status"));
        String transfer = sender.until("file_ready").str("transferId");
        assertEquals(transfer, receiver.until("file_ready").str("transferId"));
        return transfer;
    }

    @Test
    void leavingGroupOnlyReleasesThatMembersWaitingFilesInThatGroup() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        GroupDatabase groups = new GroupDatabase(database);
        for (String room : List.of("one", "two")) {
            groups.create(room, "Alice", room, 1);
            groups.join(room, "Bob", 2);
            groups.insertFile(room, room, "Alice", 3, "a.txt", 1, List.of("Bob", "Other"));
        }
        groups.leave("one", "Bob", 4);
        assertEquals(List.of("one"), groups.takeWaiting("one", "Bob"));
        assertEquals(List.of(new GroupDatabase.FileState("Bob", "unreceived"),
                new GroupDatabase.FileState("Other", "waiting")), groups.fileStates("one"));
        assertEquals("waiting", groups.fileStates("two").getFirst().status());
        assertTrue(groups.takeWaiting("one", "Bob").isEmpty());
    }

    @Test
    void restartingLocalServerExpiresOnlyUnfinishedTransfers() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        GroupDatabase groups = new GroupDatabase(database);
        groups.create("room", "Alice", "room", 1);
        groups.insertFile("shared", "room", "Alice", 2, "a.txt", 10, List.of("Bob", "Cal", "Dan"));
        groups.setFileState("shared", "Cal", "transferring");
        groups.setFileState("shared", "Dan", "done");
        for (String state : List.of("waiting", "transferring", "done")) {
            database.insert(new ChatRecord(state, "Alice", "Bob", 2, "file", "a.txt", "a.txt", 10, state, false));
        }

        var worker = new FutureTask<Void>(() -> {
            LocalServer.main(new String[]{data.toString()});
            return null;
        });
        Thread.startVirtualThread(worker);
        Path ready = data.resolve(LocalState.READY_FILE);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!Files.exists(ready) && !worker.isDone() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        if (Files.exists(ready)) {
            Files.copy(ready, data.resolve("server.stop"));
        }
        worker.get(5, TimeUnit.SECONDS);
        assertEquals("sender_left", database.findMessage("waiting").fileStatus());
        assertEquals("failed", database.findMessage("transferring").fileStatus());
        assertEquals("done", database.findMessage("done").fileStatus());
        assertEquals(List.of("sender_left", "failed", "done"),
                groups.fileStates("shared").stream().map(GroupDatabase.FileState::status).toList());
    }

    @Test
    void invalidRegistrationKeepsTheConnectionUsable() throws Exception {
        Database database = Database.offline(data);
        database.initSchema();
        try (TestServer service = new TestServer(database); Peer client = service.connect()) {
            for (String name : List.of("   ", " Original ", "a".repeat(65))) {
                client.send(Msg.of("register").put("username", name).put("password", "trial-only"));
                assertFalse(client.until("register_result").bool("ok"));
            }
            client.send(Msg.of("register").put("username", "Original").put("password", " "));
            assertFalse(client.until("register_result").bool("ok"));
            client.registerAndLogin("Original");
        }
    }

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

        private Endpoint endpoint() {
            return new Endpoint("127.0.0.1", server.getLocalPort(), false, "test-token");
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
