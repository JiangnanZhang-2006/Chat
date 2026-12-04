package qq.client;

import javafx.application.Platform;
import qq.protocol.Msg;
import qq.protocol.Wire;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class ClientSession {
    private final ClientListener listener;
    private final UnreadMailbox mailbox = new UnreadMailbox();
    private final SaveGate saves = new SaveGate();
    private final ConcurrentHashMap<String, File> outgoing = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SaveTarget> incoming = new ConcurrentHashMap<>();
    private final Set<String> waitingPeers = ConcurrentHashMap.newKeySet();
    private final Deque<String> pendingAdds = new ArrayDeque<>();
    private final Object connectLock = new Object();
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "qq-send");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile String host = "";
    private volatile String self = "";
    private volatile boolean closed;

    public ClientSession(ClientListener listener) {
        this.listener = listener;
    }

    public String selfName() {
        return self;
    }

    public int unreadCount(String username) {
        return mailbox.count(username);
    }

    public List<String> drainUnread(String username) {
        return mailbox.drain(username);
    }

    public void register(String nextHost, String username, String password) {
        worker(() -> {
            ensureConnected(nextHost);
            send(Msg.of("register").put("username", username).put("password", password));
        });
    }

    public void login(String nextHost, String username, String password) {
        worker(() -> {
            ensureConnected(nextHost);
            self = username;
            send(Msg.of("login").put("username", username).put("password", password));
        });
    }

    public void refresh() {
        worker(() -> send(Msg.of("refresh")));
    }

    public void addFriend(String username) {
        synchronized (pendingAdds) {
            pendingAdds.addLast(username);
        }
        worker(() -> {
            try {
                send(Msg.of("add_friend").put("username", username));
            } catch (IOException ex) {
                synchronized (pendingAdds) {
                    pendingAdds.removeFirstOccurrence(username);
                }
                throw ex;
            }
        });
    }

    public void accept(String username) {
        worker(() -> send(Msg.of("accept").put("username", username)));
    }

    public void reject(String username) {
        worker(() -> send(Msg.of("reject").put("username", username)));
    }

    public void sendChat(String to, String text, String id) {
        worker(() -> send(Msg.of("chat").put("to", to).put("text", text).put("id", id)));
    }

    public boolean offerFile(String to, File file) {
        String filename = FileNames.leaf(file.getName());
        if (filename.isEmpty()) {
            Platform.runLater(() -> listener.onFailed("文件名为空"));
            return false;
        }
        outgoing.put(to, file);
        waitingPeers.add(to);
        worker(() -> {
            try {
                send(Msg.of("file_offer")
                        .put("to", to)
                        .put("filename", filename)
                        .put("length", file.length()));
            } catch (IOException ex) {
                outgoing.remove(to, file);
                waitingPeers.remove(to);
                if (!closed) {
                    Platform.runLater(() -> {
                        listener.onOutgoingReady(to);
                        listener.onFailed("连接失败");
                    });
                }
            }
        });
        return true;
    }

    public void cancelOffer(String to) {
        waitingPeers.remove(to);
        outgoing.remove(to);
        worker(() -> send(Msg.of("file_cancel").put("to", to)));
    }

    public void acceptFile(String from, File directory, String filename) {
        String leaf = FileNames.leaf(filename);
        if (leaf.isEmpty() || directory == null) {
            return;
        }
        incoming.put(from, new SaveTarget(directory, leaf));
        worker(() -> send(Msg.of("file_accept").put("from", from)));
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
        Platform.runLater(() -> listener.onFailed("连接失败"));
    }

    private void ensureConnected(String nextHost) throws IOException {
        synchronized (connectLock) {
            Socket current = this.socket;
            if (current != null && current.isConnected() && !current.isClosed() && nextHost.equals(this.host)) {
                return;
            }
            closeSocket();
            Socket opened = new Socket();
            opened.setTcpNoDelay(true);
            opened.connect(new InetSocketAddress(nextHost, Wire.PORT));
            this.host = nextHost;
            this.out = opened.getOutputStream();
            this.socket = opened;
            Thread thread = new Thread(() -> readLoop(opened), "qq-reader");
            thread.setDaemon(true);
            thread.start();
        }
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
            while ((msg = Wire.read(reader)) != null) {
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
            Platform.runLater(() -> listener.onDisconnected());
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
            String filename = msg.str("filename");
            long length = msg.lng("length");
            var valid = saves.open(from);
            Platform.runLater(() -> listener.onFileIncoming(from, filename, length, valid));
            return;
        }
        if ("file_cancel".equals(type)) {
            String from = msg.str("from");
            saves.invalidate(from);
            incoming.remove(from);
            Platform.runLater(() -> listener.onFileCancel(from));
            return;
        }
        Platform.runLater(() -> deliver(msg));
    }

    private void startTransfer(Msg msg) {
        String transferId = msg.str("transferId");
        long length = msg.lng("length");
        String peer = msg.str("peer");
        String role = msg.str("role");
        String targetHost = this.host;
        String username = this.self;
        if ("sender".equals(role)) {
            waitingPeers.remove(peer);
            File file = outgoing.remove(peer);
            Platform.runLater(() -> listener.onOutgoingReady(peer));
            if (file == null || username.isEmpty() || targetHost.isEmpty()) {
                return;
            }
            Thread thread = new Thread(
                    () -> FilePump.send(targetHost, username, transferId, file, length),
                    "qq-file-send");
            thread.setDaemon(true);
            thread.start();
            return;
        }
        if (!"receiver".equals(role)) {
            return;
        }
        SaveTarget save = incoming.remove(peer);
        if (save == null || username.isEmpty() || targetHost.isEmpty()) {
            return;
        }
        Path path = save.directory().toPath().resolve(save.filename());
        Thread thread = new Thread(
                () -> FilePump.receive(targetHost, username, transferId, path, length),
                "qq-file-recv");
        thread.setDaemon(true);
        thread.start();
    }

    private void deliver(Msg msg) {
        switch (msg.type()) {
            case "register_result" -> deliverRegister(msg);
            case "login_result" -> deliverLogin(msg);
            case "friend_request" -> listener.onFriendRequest(msg.str("from"));
            case "friend_accepted" -> listener.onFriendAccepted(
                    msg.str("username"), msg.bool("online"), msg.str("message"));
            case "friend_rejected" -> listener.onFriendRejected(msg.str("username"), msg.str("message"));
            case "presence" -> listener.onPresence(msg.str("username"), msg.bool("online"));
            case "refresh_result" -> listener.onRefresh(msg.friends(), msg.requests(), mailbox.counts());
            case "chat" -> deliverChat(msg);
            case "chat_fail" -> listener.onChatFailed(msg.str("to"), msg.str("id"), msg.str("message"));
            case "file_result" -> deliverFileResult(msg);
            case "add_friend_result" -> deliverAddFriend(msg);
            case "accept_result" -> listener.onAcceptResult(
                    msg.bool("ok"), msg.str("username"), msg.bool("online"), msg.str("message"));
            case "reject_result" -> listener.onRejectResult(
                    msg.bool("ok"), msg.str("username"), msg.str("message"));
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
        if (msg.bool("ok")) {
            listener.onLoginOk(msg.friends(), msg.requests(), mailbox.counts());
            return;
        }
        listener.onFailed(textOr(msg.str("message"), "用户名或密码错误"));
    }

    private void deliverChat(Msg msg) {
        String from = msg.str("from");
        if (from.isEmpty()) {
            return;
        }
        String line = MessageText.format(msg.lng("time"), from, msg.str("text"));
        if (listener.isChatOpen(from)) {
            listener.onChatLine(from, line);
            return;
        }
        int count = mailbox.add(from, line);
        listener.onUnread(from, count);
    }

    private void deliverAddFriend(Msg msg) {
        String username;
        synchronized (pendingAdds) {
            username = pendingAdds.pollFirst();
        }
        if (username == null) {
            username = "";
        }
        listener.onAddFriendResult(username, msg.str("message"), msg.bool("online"));
    }

    private void deliverFileResult(Msg msg) {
        String message = msg.str("message");
        List<String> stopped;
        if ("传输失败".equals(message)) {
            stopped = List.of();
        } else {
            stopped = new ArrayList<>(waitingPeers);
            for (String peer : stopped) {
                waitingPeers.remove(peer);
                outgoing.remove(peer);
            }
        }
        listener.onFileResult(message, stopped);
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
