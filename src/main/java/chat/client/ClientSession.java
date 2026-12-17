package chat.client;

import javafx.application.Platform;
import chat.protocol.Avatar;
import chat.protocol.HistoryPage;
import chat.protocol.Msg;
import chat.protocol.Quote;
import chat.protocol.Wire;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class ClientSession {
    private boolean historyPages;
    private final ClientListener listener;
    private final SaveGate saves = new SaveGate();
    private final ConcurrentHashMap<String, File> outgoing = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SaveTarget> incoming = new ConcurrentHashMap<>();
    private final Object connectLock = new Object();
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "chat-send");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile Endpoint endpoint;
    private volatile String self = "";
    private volatile boolean closed;

    public ClientSession(ClientListener listener) {
        this.listener = listener;
    }

    public String selfName() {
        return self;
    }

    public void register(Endpoint target, String username, String password) {
        authenticate(target, "register", username, password);
    }

    public void login(Endpoint target, String username, String password) {
        authenticate(target, "login", username, password);
    }

    private void authenticate(Endpoint target, String action, String username, String password) {
        worker(() -> {
            try {
                ensureConnected(target);
                if ("login".equals(action)) {
                    self = username;
                }
                send(Msg.of(action).put("username", username).put("password", password));
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (!closed) {
                        listener.onConnectionFailed();
                    }
                });
            }
        });
    }

    public void refresh(String peer) {
        worker(() -> {
            Msg msg = Msg.of("refresh");
            if (peer != null && !peer.isEmpty()) {
                msg.put("username", peer);
            }
            send(msg);
        });
    }

    public void history(String username) {
        worker(() -> send(Msg.of("history").put("username", username)));
    }

    public boolean supportsHistoryPages() {
        return historyPages;
    }

    public void historyPage(HistoryPage.Request request) {
        worker(() -> send(request.message()));
    }

    public void read(String username) {
        worker(() -> send(Msg.of("read").put("username", username)));
    }

    public void lookup(String username) {
        worker(() -> send(Msg.of("lookup").put("username", username)));
    }

    public void addFriend(String username) {
        worker(() -> send(Msg.of("add_friend").put("username", username)));
    }

    public void accept(String username) {
        worker(() -> send(Msg.of("accept").put("username", username)));
    }

    public void reject(String username) {
        worker(() -> send(Msg.of("reject").put("username", username)));
    }

    public void changePassword(String oldPassword, String newPassword) {
        worker(() -> send(Msg.of("password")
                .put("oldPassword", oldPassword == null ? "" : oldPassword)
                .put("newPassword", newPassword == null ? "" : newPassword)));
    }

    public void setAvatar(String mime, String data) {
        worker(() -> send(Msg.of("avatar_set")
                .put("avatarMime", mime == null ? "" : mime)
                .put("avatar", data == null ? "" : data)));
    }

    public void clearAvatar() {
        worker(() -> send(Msg.of("avatar_clear")));
    }

    public void sendChat(String to, String text, String id) {
        sendChat(to, text, id, Quote.NONE, "");
    }

    public void sendChat(String to, String text, String id, Quote quote, String pieces) {
        worker(() -> send(Msg.of("chat").put("to", to).put("text", text).put("id", id).putQuote(quote, pieces)));
    }

    public void unfriend(String username) {
        worker(() -> send(Msg.of("unfriend").put("username", username)));
    }

    public void hideMessage(String id) {
        worker(() -> send(Msg.of("hide_message").put("id", id)));
    }

    public void recallMessage(String id) {
        worker(() -> send(Msg.of("recall_message").put("id", id)));
    }

    public void hideGroupMessage(String groupId, String id) {
        worker(() -> send(Msg.of("group_hide_message").put("groupId", groupId).put("id", id)));
    }

    public void recallGroupMessage(String groupId, String id) {
        worker(() -> send(Msg.of("group_recall_message").put("groupId", groupId).put("id", id)));
    }

    public boolean offerFile(String to, File file, String id) {
        return offerFile(to, file, id, Quote.NONE);
    }

    public boolean offerFile(String to, File file, String id, Quote quote) {
        String filename = FileNames.leaf(file.getName());
        if (filename.isEmpty()) {
            Platform.runLater(() -> listener.onFailed("文件名为空"));
            return false;
        }
        outgoing.put(id, file);
        worker(() -> {
            try {
                send(Msg.of("file_offer")
                        .put("to", to)
                        .put("filename", filename)
                        .put("length", file.length())
                        .put("id", id)
                        .putQuote(quote, ""));
            } catch (IOException ex) {
                outgoing.remove(id, file);
                if (!closed) {
                    Platform.runLater(() -> listener.onFileResult(id, "未送达"));
                }
            }
        });
        return true;
    }

    public boolean offerGroupFile(String groupId, File file, String id) {
        return offerGroupFile(groupId, file, id, Quote.NONE);
    }

    public boolean offerGroupFile(String groupId, File file, String id, Quote quote) {
        String filename = FileNames.leaf(file.getName());
        if (filename.isEmpty()) {
            Platform.runLater(() -> listener.onFailed("文件名为空"));
            return false;
        }
        outgoing.put(id, file);
        worker(() -> {
            try {
                send(Msg.of("group_file")
                        .put("groupId", groupId)
                        .put("filename", filename)
                        .put("length", file.length())
                        .put("id", id)
                        .putQuote(quote, ""));
            } catch (IOException ex) {
                outgoing.remove(id, file);
                if (!closed) {
                    Platform.runLater(() -> listener.onGroupFail("未送达", id));
                }
            }
        });
        return true;
    }

    public void cancelOffer(String id) {
        worker(() -> send(Msg.of("file_cancel").put("id", id)));
    }

    public AtomicBoolean openSave(String id) {
        return saves.open(id);
    }

    public void acceptFile(String from, File directory, String filename, String id) {
        String leaf = FileNames.leaf(filename);
        if (leaf.isEmpty() || directory == null || id == null || id.isEmpty()) {
            return;
        }
        incoming.put(id, new SaveTarget(directory, leaf));
        worker(() -> send(Msg.of("file_accept").put("from", from).put("id", id)));
    }

    public void fileStates(String id) {
        worker(() -> send(Msg.of("group_file_states").put("id", id)));
    }

    public void createGroup(String name) {
        worker(() -> send(Msg.of("group_create").put("name", name)));
    }

    public void renameGroup(String groupId, String name) {
        worker(() -> send(Msg.of("group_rename").put("groupId", groupId).put("name", name)));
    }

    public void inviteGroup(String groupId, String username) {
        worker(() -> send(Msg.of("group_invite").put("groupId", groupId).put("username", username)));
    }

    public void acceptGroup(String groupId) {
        worker(() -> send(Msg.of("group_accept").put("groupId", groupId)));
    }

    public void rejectGroup(String groupId) {
        worker(() -> send(Msg.of("group_reject").put("groupId", groupId)));
    }

    public void leaveGroup(String groupId) {
        worker(() -> send(Msg.of("group_leave").put("groupId", groupId)));
    }

    public void kickGroup(String groupId, String username) {
        worker(() -> send(Msg.of("group_kick").put("groupId", groupId).put("username", username)));
    }

    public void adminGroup(String groupId, String username, boolean admin) {
        worker(() -> send(Msg.of("group_admin").put("groupId", groupId).put("username", username).put("admin", admin)));
    }

    public void disbandGroup(String groupId) {
        worker(() -> send(Msg.of("group_disband").put("groupId", groupId)));
    }

    public void hideGroup(String groupId) {
        worker(() -> send(Msg.of("group_hide").put("groupId", groupId)));
    }

    public void sendGroup(String groupId, String text, String id) {
        sendGroup(groupId, text, id, Quote.NONE, "");
    }

    public void sendGroup(String groupId, String text, String id, Quote quote, String pieces) {
        worker(() -> send(Msg.of("group_text")
                .put("groupId", groupId)
                .put("text", text)
                .put("id", id)
                .putQuote(quote, pieces)));
    }

    public void openGroup(String groupId) {
        worker(() -> send(Msg.of("group_open").put("groupId", groupId)));
    }

    public void loadGroup(String groupId) {
        worker(() -> send(Msg.of("group_history").put("groupId", groupId)));
    }

    public void readers(String messageId) {
        worker(() -> send(Msg.of("group_readers").put("id", messageId)));
    }

    public void ding(String messageId) {
        worker(() -> send(Msg.of("group_ding").put("id", messageId)));
    }

    public void close() {
        closed = true;
        io.shutdownNow();
        synchronized (connectLock) {
            closeSocket();
        }
    }

    private void worker(IoTask task) {
        if (closed) {
            return;
        }
        try {
            io.execute(() -> {
                if (closed) {
                    return;
                }
                try {
                    task.run();
                } catch (IOException ex) {
                    failIo();
                }
            });
        } catch (RejectedExecutionException ex) {
            return;
        }
    }

    private void failIo() {
        if (closed) {
            return;
        }
        Platform.runLater(() -> {
            if (!closed) {
                listener.onFailed("连接失败");
            }
        });
    }

    private void ensureConnected(Endpoint target) throws IOException {
        Socket current = socket;
        if (current != null && current.isConnected() && !current.isClosed() && target.equals(endpoint)) {
            return;
        }
        synchronized (connectLock) {
            closeSocket();
        }
        Socket opened = target.open();
        synchronized (connectLock) {
            if (closed) {
                opened.close();
                throw new IOException("连接已关闭");
            }
            this.endpoint = target;
            this.out = opened.getOutputStream();
            this.socket = opened;
        }
        Thread thread = new Thread(() -> readLoop(opened), "chat-reader");
        thread.setDaemon(true);
        thread.start();
    }

    private void closeSocket() {
        Socket current = this.socket;
        this.socket = null;
        this.out = null;
        if (current == null) {
            return;
        }
        try {
            current.close();
        } catch (IOException ignored) {
            return;
        }
    }

    private void send(Msg msg) throws IOException {
        OutputStream output = this.out;
        if (output == null) {
            throw new IOException("未连接");
        }
        Wire.send(output, msg);
    }

    private void readLoop(Socket current) {
        try {
            OutputStream output = current.getOutputStream();
            BufferedReader reader = Wire.reader(current.getInputStream());
            Msg msg;
            while ((msg = Wire.read(reader)) != null && !closed) {
                // A pre-login connection has a server-side deadline. Retire it before
                // enabling another attempt so expiry cannot switch the form to local mode.
                if ("register_result".equals(msg.type()) || ("login_result".equals(msg.type()) && !msg.bool("ok"))) {
                    synchronized (connectLock) {
                        if (current != socket) {
                            return;
                        }
                        closeSocket();
                    }
                    handle(output, msg);
                    return;
                }
                handle(output, msg);
            }
            end(current);
        } catch (IOException ex) {
            end(current);
        } catch (RuntimeException ex) {
            end(current);
        }
    }

    private void end(Socket current) {
        if (!closed && current == this.socket) {
            Platform.runLater(() -> {
                if (!closed && current == socket) {
                    listener.onDisconnected();
                }
            });
        }
    }

    private void handle(OutputStream output, Msg msg) throws IOException {
        String type = msg.type();
        if ("ping".equals(type)) {
            Wire.send(output, Msg.of("pong"));
            return;
        }
        if ("file_ready".equals(type)) {
            startTransfer(msg);
            return;
        }
        if ("file_incoming".equals(type)) {
            String from = msg.str("from");
            Platform.runLater(() -> listener.onFileIncoming(
                    msg.str("id"), from, msg.str("filename"), msg.lng("length"), msg.lng("time"), msg.bool("replay"),
                    msg.quote()));
            return;
        }
        if ("file_cancel".equals(type)) {
            String id = msg.str("id");
            saves.invalidate(id);
            incoming.remove(id);
            Platform.runLater(() -> listener.onFileCancel(id));
            return;
        }
        Platform.runLater(() -> {
            if (!closed) {
                deliver(msg);
            }
        });
    }

    private void startTransfer(Msg msg) {
        String transferId = msg.str("transferId");
        long length = msg.lng("length");
        String role = msg.str("role");
        Endpoint target = this.endpoint;
        String username = this.self;
        String id = msg.str("id");
        if ("sender".equals(role)) {
            File file = outgoing.get(id);
            if (file == null || username.isEmpty() || target == null) {
                return;
            }
            Thread thread = new Thread(
                    () -> FilePump.send(target, username, transferId, file, length),
                    "chat-file-send");
            thread.setDaemon(true);
            thread.start();
            return;
        }
        if (!"receiver".equals(role)) {
            return;
        }
        SaveTarget save = incoming.remove(id);
        if (save == null || username.isEmpty() || target == null) {
            return;
        }
        Path path = FileNames.unused(save.directory().toPath(), save.filename());
        Thread thread = new Thread(
                () -> FilePump.receive(target, username, transferId, path, length),
                "chat-file-recv");
        thread.setDaemon(true);
        thread.start();
    }

    private void deliver(Msg msg) {
        switch (msg.type()) {
            case "register_result" -> deliverRegister(msg);
            case "login_result" -> deliverLogin(msg);
            case "refresh_result" -> deliverSnapshot(false, msg);
            case "history_result" -> listener.onHistory(msg.str("username"), msg.messages());
            case "history_page_result" -> listener.onHistoryPage(HistoryPage.Reply.read(msg));
            case "chat_ack" -> listener.onChatAck(msg.str("id"), msg.lng("time"));
            case "chat" -> listener.onIncomingText(
                    msg.str("id"), msg.str("from"), msg.str("text"), msg.lng("time"), msg.quote(), msg.str("pieceQuotes"));
            case "chat_fail" -> listener.onChatFail(msg.str("id"));
            case "read_receipt" -> listener.onRead(msg.ids());
            case "presence" -> listener.onPresence(msg.str("username"), msg.bool("online"));
            case "friend_request" -> listener.onFriendRequest(
                    msg.str("from"), msg.str("color"), msg.bool("online"), msg.card());
            case "friend_accepted" -> listener.onFriendAccepted(
                    msg.str("username"), msg.str("color"), msg.bool("online"), msg.card());
            case "friend_rejected" -> listener.onFriendRejected(msg.str("username"), msg.str("color"), msg.card());
            case "lookup_result" -> listener.onLookup(
                    msg.str("query"), msg.str("status"), msg.str("username"), msg.str("color"), avatar(msg));
            case "add_friend_result" -> listener.onAddFriend(
                    msg.bool("ok"), msg.str("username"), msg.str("color"), msg.bool("online"), msg.bool("friend"), msg.str("message"));
            case "accept_result" -> listener.onAccept(
                    msg.bool("ok"), msg.str("username"), msg.str("color"), msg.bool("online"), msg.str("message"), msg.card());
            case "reject_result" -> listener.onReject(
                    msg.bool("ok"), msg.str("username"), msg.str("color"), msg.str("message"), msg.card());
            case "unfriend_result" -> listener.onUnfriend(msg.bool("ok"), msg.str("username"), msg.str("message"));
            case "unfriended" -> listener.onUnfriended(msg.str("username"));
            case "hide_result", "group_hide_result" -> listener.onHideResult(msg.str("id"), msg.bool("ok"), msg.str("message"));
            case "recall_result", "group_recall_result" -> listener.onRecallResult(
                    msg.str("id"), msg.bool("ok"), msg.str("message"), msg.lng("time"), msg.str("from"), msg.str("to"));
            case "recalled" -> listener.onRecalled(msg.str("id"), msg.str("from"), msg.lng("time"));
            case "quote_gone" -> listener.onQuoteGone(msg.str("id"), msg.str("from"), msg.str("to"), msg.str("groupId"));
            case "file_status" -> listener.onFileStatus(msg.str("id"), msg.str("status"), msg.lng("time"));
            case "file_result" -> listener.onFileResult(msg.str("id"), msg.str("message"));
            case "group_file_states_result" -> listener.onFileStates(
                    msg.str("id"), msg.str("filename"), msg.names("people"), msg.names("statuses"));
            case "password_result" -> listener.onPasswordResult(msg.bool("ok"), msg.str("message"));
            case "avatar_result" -> listener.onAvatarResult(msg.bool("ok"), msg.str("message"), avatar(msg));
            case "avatar" -> listener.onAvatar(msg.str("username"), avatar(msg));
            case "group_state" -> {
                if (msg.group() != null) {
                    listener.onGroup(msg.group());
                }
            }
            case "group_gone" -> listener.onGroupGone(msg.str("groupId"));
            case "group_line" -> listener.onGroupLines(msg.str("groupId"), msg.lines(), false);
            case "group_history_result" -> listener.onGroupLines(msg.str("groupId"), msg.lines(), true);
            case "group_receipt" -> listener.onGroupReceipt(msg.str("groupId"), msg.str("id"), (int) msg.lng("unread"));
            case "group_readers_result" -> listener.onGroupReaders(msg.str("id"), msg.names("read"), msg.names("unread"));
            case "group_ding_result" -> listener.onGroupDing(msg.str("id"), (int) msg.lng("count"));
            case "direct_card" -> {
                if (msg.card() != null) {
                    listener.onDirectCard(msg.card());
                }
            }
            case "group_fail" -> listener.onGroupFail(msg.str("message"), msg.str("id"));
            default -> {
                return;
            }
        }
    }

    private void deliverRegister(Msg msg) {
        if (msg.bool("ok")) {
            listener.onRegisterOk();
            return;
        }
        listener.onFailed(textOr(msg.str("message"), "注册失败"));
    }

    private void deliverLogin(Msg msg) {
        if (!msg.bool("ok")) {
            listener.onFailed(textOr(msg.str("message"), "用户名或密码错误"));
            return;
        }
        String name = msg.str("username");
        if (!name.isEmpty()) {
            self = name;
        }
        historyPages = msg.bool("historyPages");
        deliverSnapshot(true, msg);
    }

    private void deliverSnapshot(boolean login, Msg msg) {
        listener.onSnapshot(login, self, msg.str("color"), avatar(msg), msg.friends(), msg.people("requests"),
                msg.people("outgoing"), msg.sessions(), msg.groups());
    }

    private static Avatar avatar(Msg msg) {
        String mime = msg.str("avatarMime");
        String data = msg.str("avatar");
        if (mime.isEmpty() || data.isEmpty()) {
            return Avatar.NONE;
        }
        return new Avatar(mime, data);
    }

    private static String textOr(String message, String fallback) {
        if (message == null || message.isEmpty()) {
            return fallback;
        }
        return message;
    }

    private record SaveTarget(File directory, String filename) {
    }

    private interface IoTask {
        void run() throws IOException;
    }
}
