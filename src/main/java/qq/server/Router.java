package qq.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import qq.protocol.FriendView;
import qq.protocol.Msg;
import qq.protocol.Wire;
import qq.server.db.Database;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

final class Router {
    private static final ObjectMapper MAPPER = new ObjectMapper();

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
            case "refresh" -> refresh(session);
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
        Session previous = online.replace(username, session);
        if (previous != null && previous != session) {
            previous.markReplaced();
            previous.closeSocket();
        }
        List<FriendView> friends = friendViews(username);
        List<String> requests = database.requestsTo(username);
        Wire.send(session.out(), Msg.of("login_result")
                .put("ok", true)
                .put("message", "")
                .putFriends(friends)
                .putRequests(requests));
        Msg presence = Msg.of("presence").put("username", username).put("online", true);
        for (FriendView friend : friends) {
            online.send(friend.username(), presence);
        }
        session.scheduleLoginPing();
    }

    private void refresh(Session session) throws SQLException, IOException {
        String username = session.username();
        Wire.send(session.out(), Msg.of("refresh_result")
                .put("ok", true)
                .put("message", "")
                .putFriends(friendViews(username))
                .putRequests(database.requestsTo(username)));
    }

    private void addFriend(Session session, Msg msg) throws SQLException, IOException {
        Database.AddFriend result = database.addFriend(session.username(), msg.str("username"));
        switch (result.status()) {
            case MISSING -> addFriendResult(session, false, "该用户不存在");
            case SELF -> addFriendResult(session, false, "不能添加自己");
            case FRIEND -> addFriendResult(session, false, "已是好友");
            case ALREADY_SENT -> addFriendResult(session, false, "已发送过申请");
            case BECAME -> {
                Wire.send(session.out(), Msg.of("add_friend_result")
                        .put("ok", true)
                        .put("message", "已成为好友")
                        .put("online", online.isOnline(result.other())));
                online.send(result.other(), Msg.of("friend_accepted")
                        .put("username", session.username())
                        .put("online", online.isOnline(session.username()))
                        .put("message", ""));
            }
            case SENT -> {
                addFriendResult(session, true, "申请已发送");
                online.send(result.other(), Msg.of("friend_request").put("from", session.username()));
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
        Wire.send(session.out(), Msg.of("accept_result")
                .put("ok", true)
                .put("username", requester)
                .put("online", online.isOnline(requester)));
        online.send(requester, Msg.of("friend_accepted")
                .put("username", session.username())
                .put("online", online.isOnline(session.username()))
                .put("message", "对方已同意"));
    }

    private void reject(Session session, Msg msg) throws SQLException, IOException {
        String requester = database.reject(session.username(), msg.str("username"));
        if (requester == null) {
            Wire.send(session.out(), Msg.of("reject_result")
                    .put("ok", false)
                    .put("message", "申请不存在"));
            return;
        }
        Wire.send(session.out(), Msg.of("reject_result")
                .put("ok", true)
                .put("username", requester));
        online.send(requester, Msg.of("friend_rejected")
                .put("username", session.username())
                .put("message", "对方已拒绝"));
    }

    private void chat(Session session, Msg msg) throws SQLException, IOException {
        String to = msg.str("to");
        String text = msg.str("text");
        Session target = online.get(to);
        if (target == null && !to.isEmpty()) {
            String found = database.findUser(to);
            if (found != null) {
                target = online.get(found);
            }
        }
        if (target == null) {
            sendChatFail(session, msg, to, text);
            return;
        }
        Msg forward = Msg.of("chat")
                .put("from", session.username())
                .put("to", to)
                .put("text", text);
        copyId(msg, forward);
        forward.put("time", System.currentTimeMillis());
        try {
            Wire.send(target.out(), forward);
        } catch (IOException ex) {
            target.closeSocket();
            sendChatFail(session, msg, to, text);
        }
    }

    private void fileOffer(Session session, Msg msg) throws SQLException, IOException {
        String target = resolveOnline(msg.str("to"));
        if (target == null) {
            Wire.send(session.out(), Msg.of("file_result").put("message", "对方不在线"));
            return;
        }
        files.offer(session, target, msg.str("filename"), msg.lng("length"));
    }

    private void fileCancel(Session session, Msg msg) throws SQLException {
        files.cancel(session, resolveUser(msg.str("to")));
    }

    private void fileAccept(Session session, Msg msg) throws SQLException, IOException {
        files.accept(session, resolveUser(msg.str("from")));
    }

    private void offline(String username) {
        try {
            Msg presence = Msg.of("presence").put("username", username).put("online", false);
            for (String friend : database.friendsOf(username)) {
                online.send(friend, presence);
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        }
        files.onUserLeft(username);
    }

    private List<FriendView> friendViews(String username) throws SQLException {
        List<FriendView> views = new ArrayList<>();
        for (String name : database.friendsOf(username)) {
            views.add(new FriendView(name, online.isOnline(name)));
        }
        return views;
    }

    private String resolveOnline(String raw) throws SQLException {
        if (online.isOnline(raw)) {
            return raw;
        }
        String found = database.findUser(raw);
        if (found != null && online.isOnline(found)) {
            return found;
        }
        return null;
    }

    private String resolveUser(String raw) throws SQLException {
        if (raw.isEmpty()) {
            return raw;
        }
        String found = database.findUser(raw);
        if (found == null) {
            return raw;
        }
        return found;
    }

    private static void addFriendResult(Session session, boolean ok, String message) throws IOException {
        Wire.send(session.out(), Msg.of("add_friend_result").put("ok", ok).put("message", message));
    }

    private static void sendChatFail(Session session, Msg msg, String to, String text) throws IOException {
        Msg fail = Msg.of("chat_fail")
                .put("to", to)
                .put("text", text);
        copyId(msg, fail);
        fail.put("message", "对方不在线");
        Wire.send(session.out(), fail);
    }

    private static void copyId(Msg source, Msg target) {
        JsonNode id;
        try {
            id = MAPPER.readTree(source.toJson()).get("id");
        } catch (IOException ex) {
            return;
        }
        if (id == null || id.isNull()) {
            return;
        }
        if (id.isTextual()) {
            target.put("id", id.asText());
            return;
        }
        if (id.isNumber()) {
            target.put("id", id.asLong());
            return;
        }
        if (id.isBoolean()) {
            target.put("id", id.asBoolean());
        }
    }
}
