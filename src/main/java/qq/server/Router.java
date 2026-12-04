package qq.server;

import qq.protocol.AvatarColors;
import qq.protocol.ChatRecord;
import qq.protocol.ChatTexts;
import qq.protocol.FriendView;
import qq.protocol.Msg;
import qq.protocol.SessionView;
import qq.protocol.Wire;
import qq.server.db.Database;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

final class Router {
    private final Database database;
    private final OnlineTable online;
    private final FileHub files;
    private final ScheduledExecutorService scheduler;

    Router(Database database, OnlineTable online, FileHub files, ScheduledExecutorService scheduler) {
        this.database = database;
        this.online = online;
        this.files = files;
        this.scheduler = scheduler;
    }

    ScheduledExecutorService scheduler() {
        return scheduler;
    }

    void handleFile(Socket socket, InputStream input, Msg msg) {
        files.handleHello(socket, input, msg);
    }

    void handle(Session session, Msg msg) throws SQLException, IOException {
        String type = msg.type();
        if ("pong".equals(type)) {
            if (session.username() != null) {
                session.onPong();
            }
            return;
        }
        if (session.username() == null && !"register".equals(type) && !"login".equals(type)) {
            return;
        }
        switch (type) {
            case "register" -> register(session, msg);
            case "login" -> login(session, msg);
            case "refresh" -> refresh(session, msg);
            case "history" -> history(session, msg);
            case "read" -> read(session, msg);
            case "add_friend" -> addFriend(session, msg);
            case "accept" -> accept(session, msg);
            case "reject" -> reject(session, msg);
            case "chat" -> chat(session, msg);
            case "file_offer" -> fileOffer(session, msg);
            case "file_cancel" -> fileCancel(session, msg);
            case "file_accept" -> fileAccept(session, msg);
            default -> {
            }
        }
    }

    void disconnect(Session session) {
        if (!session.markClosed()) {
            return;
        }
        session.cancelPing();
        if (session.isReplaced()) {
            return;
        }
        String name = session.username();
        if (name == null) {
            return;
        }
        if (online.removeIfSame(name, session)) {
            offline(name);
        }
    }

    void onFileStatus(String messageId, String from, String to, String status, boolean alertSender, String alert) {
        try {
            if (messageId != null && !messageId.isEmpty()) {
                database.updateFileStatus(messageId, status);
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        }
        if (messageId != null && !messageId.isEmpty()) {
            Msg push = Msg.of("file_status").put("id", messageId).put("status", status);
            online.send(from, push);
            if (!from.equals(to)) {
                online.send(to, push);
            }
        }
        if (alertSender && alert != null && !alert.isEmpty()) {
            Msg result = Msg.of("file_result").put("message", alert);
            if (messageId != null && !messageId.isEmpty()) {
                result.put("id", messageId);
            }
            online.send(from, result);
        }
    }

    private void register(Session session, Msg msg) throws SQLException, IOException {
        Database.RegisterStatus status = database.register(msg.str("username"), msg.str("password"));
        boolean ok = status == Database.RegisterStatus.CREATED;
        String message = switch (status) {
            case EMPTY -> "用户名不能为空";
            case TAKEN -> "该用户名已被注册";
            case CREATED -> "注册成功";
        };
        Wire.send(session.out(), Msg.of("register_result").put("ok", ok).put("message", message));
    }

    private void login(Session session, Msg msg) throws SQLException, IOException {
        String username = database.authenticate(msg.str("username"), msg.str("password"));
        if (username == null) {
            Wire.send(session.out(), Msg.of("login_result")
                    .put("ok", false)
                    .put("message", "用户名或密码错误"));
            return;
        }
        String previousName = session.username();
        if (previousName != null && !previousName.equals(username)) {
            if (online.removeIfSame(previousName, session)) {
                offline(previousName);
            }
        }
        session.setUsername(username);
        Msg result = snapshot("login_result", username).put("username", username);
        Wire.send(session.out(), result);
        Session previous = online.replace(username, session);
        if (previous != null && previous != session) {
            previous.markReplaced();
            previous.closeSocket();
        }
        broadcast(username, true);
        session.scheduleLoginPing();
    }

    private void refresh(Session session, Msg msg) throws SQLException, IOException {
        String username = session.username();
        Wire.send(session.out(), snapshot("refresh_result", username));
        String peer = resolveUser(msg.str("username"));
        if (!peer.isEmpty()) {
            sendHistory(session, peer);
        }
    }

    private void history(Session session, Msg msg) throws SQLException, IOException {
        String peer = resolveUser(msg.str("username"));
        if (peer.isEmpty()) {
            return;
        }
        sendHistory(session, peer);
    }

    private void read(Session session, Msg msg) throws SQLException {
        String peer = resolveUser(msg.str("username"));
        if (peer.isEmpty()) {
            return;
        }
        List<String> ids = database.markRead(session.username(), peer);
        if (ids.isEmpty()) {
            return;
        }
        online.send(peer, Msg.of("read_receipt").put("username", session.username()).putIds(ids));
    }

    private void addFriend(Session session, Msg msg) throws SQLException, IOException {
        Database.AddFriend result = database.addFriend(session.username(), msg.str("username"));
        switch (result.status()) {
            case MISSING -> addFriendResult(session, false, "该用户不存在", "", false, "", false, null);
            case SELF -> addFriendResult(session, false, "不能添加自己", result.other(), false, "", false, null);
            case FRIEND -> addFriendResult(session, false, "已是好友", result.other(), false, "", false, null);
            case ALREADY_SENT -> addFriendResult(session, false, "已发送过申请", result.other(), false, "", false, null);
            case BECAME -> {
                ChatRecord card = store(session.username(), result.other(), "reply", ChatTexts.ACCEPTED);
                addFriendResult(session, true, "", result.other(), online.isOnline(result.other()),
                        database.colorOf(result.other()), true, card);
                online.send(result.other(), Msg.of("friend_accepted")
                        .put("username", session.username())
                        .put("online", true)
                        .put("color", database.colorOf(session.username()))
                        .putCard(card));
            }
            case SENT -> {
                ChatRecord card = store(session.username(), result.other(), "request", ChatTexts.REQUEST);
                addFriendResult(session, true, "", result.other(), online.isOnline(result.other()),
                        database.colorOf(result.other()), false, card);
                online.send(result.other(), Msg.of("friend_request")
                        .put("from", session.username())
                        .put("online", true)
                        .put("color", database.colorOf(session.username()))
                        .putCard(card));
            }
        }
    }

    private void accept(Session session, Msg msg) throws SQLException, IOException {
        String requester = database.accept(session.username(), msg.str("username"));
        if (requester == null) {
            Wire.send(session.out(), Msg.of("accept_result")
                    .put("ok", false)
                    .put("message", "申请不存在"));
            return;
        }
        ChatRecord card = store(session.username(), requester, "reply", ChatTexts.ACCEPTED);
        Wire.send(session.out(), Msg.of("accept_result")
                .put("ok", true)
                .put("username", requester)
                .put("online", online.isOnline(requester))
                .put("color", database.colorOf(requester))
                .putCard(card));
        online.send(requester, Msg.of("friend_accepted")
                .put("username", session.username())
                .put("online", true)
                .put("color", database.colorOf(session.username()))
                .putCard(card));
    }

    private void reject(Session session, Msg msg) throws SQLException, IOException {
        String requester = database.reject(session.username(), msg.str("username"));
        if (requester == null) {
            Wire.send(session.out(), Msg.of("reject_result")
                    .put("ok", false)
                    .put("message", "申请不存在"));
            return;
        }
        ChatRecord card = store(session.username(), requester, "reply", ChatTexts.REJECTED);
        Wire.send(session.out(), Msg.of("reject_result")
                .put("ok", true)
                .put("username", requester)
                .put("color", database.colorOf(requester))
                .putCard(card));
        online.send(requester, Msg.of("friend_rejected")
                .put("username", session.username())
                .put("color", database.colorOf(session.username()))
                .putCard(card));
    }

    private void chat(Session session, Msg msg) throws SQLException, IOException {
        String me = session.username();
        String to = resolveUser(msg.str("to"));
        String text = msg.str("text");
        String id = msg.str("id");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
        }
        if (to.isEmpty() || text.isEmpty() || !database.isFriend(me, to)) {
            sendChatFail(session, id, msg.str("to"));
            return;
        }
        long time = System.currentTimeMillis();
        ChatRecord record = new ChatRecord(id, me, to, time, "text", text, "", 0L, "", false);
        try {
            database.insert(record);
        } catch (SQLException ex) {
            sendChatFail(session, id, to);
            return;
        }
        Wire.send(session.out(), Msg.of("chat_ack").put("id", id).put("to", to).put("time", time));
        Session target = online.get(to);
        if (target == null) {
            return;
        }
        try {
            Wire.send(target.out(), Msg.of("chat")
                    .put("id", id)
                    .put("from", me)
                    .put("to", to)
                    .put("text", text)
                    .put("time", time));
        } catch (IOException ex) {
            target.closeSocket();
        }
    }

    private void fileOffer(Session session, Msg msg) throws SQLException, IOException {
        String me = session.username();
        String to = resolveUser(msg.str("to"));
        String id = msg.str("id");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
        }
        String filename = FileHub.baseName(msg.str("filename"));
        long length = msg.lng("length");
        if (to.isEmpty() || filename.isEmpty() || !database.isFriend(me, to)) {
            Wire.send(session.out(), Msg.of("file_result").put("id", id).put("message", "未送达"));
            return;
        }
        long time = System.currentTimeMillis();
        if (!online.isOnline(to)) {
            database.insert(new ChatRecord(id, me, to, time, "file", filename, filename, length, "offline", false));
            Wire.send(session.out(), Msg.of("file_status")
                    .put("id", id)
                    .put("status", "offline")
                    .put("time", time)
                    .put("to", to));
            Wire.send(session.out(), Msg.of("file_result").put("id", id).put("message", "对方不在线"));
            return;
        }
        database.insert(new ChatRecord(id, me, to, time, "file", filename, filename, length, "waiting", false));
        Wire.send(session.out(), Msg.of("file_status")
                .put("id", id)
                .put("status", "waiting")
                .put("time", time)
                .put("to", to)
                .put("filename", filename)
                .put("length", length));
        files.offer(session, to, filename, length, id, time);
    }

    private void fileCancel(Session session, Msg msg) throws SQLException {
        files.cancel(session, resolveUser(msg.str("to")));
    }

    private void fileAccept(Session session, Msg msg) throws SQLException, IOException {
        files.accept(session, resolveUser(msg.str("from")));
    }

    private void offline(String username) {
        broadcast(username, false);
        files.onUserLeft(username);
    }

    private void broadcast(String username, boolean onlineNow) {
        try {
            Msg presence = Msg.of("presence").put("username", username).put("online", onlineNow);
            for (String peer : database.peers(username)) {
                online.send(peer, presence);
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        }
    }

    private Msg snapshot(String type, String username) throws SQLException {
        List<FriendView> friends = new ArrayList<>();
        for (String name : database.friendsOf(username)) {
            friends.add(person(name));
        }
        List<FriendView> requests = new ArrayList<>();
        for (String name : database.requestsTo(username)) {
            requests.add(person(name));
        }
        List<FriendView> outgoing = new ArrayList<>();
        for (String name : database.requestsFrom(username)) {
            outgoing.add(person(name));
        }
        List<SessionView> sessions = new ArrayList<>();
        for (Database.SessionSeed seed : database.sessionSeeds(username)) {
            sessions.add(new SessionView(
                    seed.username(),
                    seed.color(),
                    online.isOnline(seed.username()),
                    seed.preview(),
                    seed.time(),
                    seed.unread()));
        }
        return Msg.of(type)
                .put("ok", true)
                .put("message", "")
                .put("color", database.colorOf(username))
                .putFriends(friends)
                .putPeople("requests", requests)
                .putPeople("outgoing", outgoing)
                .putSessions(sessions);
    }

    private FriendView person(String username) throws SQLException {
        return new FriendView(username, online.isOnline(username), database.colorOf(username));
    }

    private void sendHistory(Session session, String peer) throws SQLException, IOException {
        Wire.send(session.out(), Msg.of("history_result")
                .put("username", peer)
                .putMessages(database.history(session.username(), peer)));
    }

    private ChatRecord store(String from, String to, String kind, String body) throws SQLException {
        String id = UUID.randomUUID().toString();
        long time = System.currentTimeMillis();
        return database.insert(new ChatRecord(id, from, to, time, kind, body, "", 0L, "", false));
    }

    private String resolveUser(String raw) throws SQLException {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String found = database.findUser(raw);
        if (found == null) {
            return raw;
        }
        return found;
    }

    private static void addFriendResult(Session session, boolean ok, String message, String username,
                                        boolean online, String color, boolean friend, ChatRecord card) throws IOException {
        Msg result = Msg.of("add_friend_result")
                .put("ok", ok)
                .put("message", message)
                .put("username", username)
                .put("online", online)
                .put("color", color == null ? AvatarColors.normalize(null) : color)
                .put("friend", friend);
        if (card != null) {
            result.putCard(card);
        }
        Wire.send(session.out(), result);
    }

    private static void sendChatFail(Session session, String id, String to) throws IOException {
        Wire.send(session.out(), Msg.of("chat_fail")
                .put("id", id)
                .put("to", to)
                .put("message", "未送达"));
    }
}
