package chat.server;

import chat.protocol.Avatar;
import chat.protocol.AvatarColors;
import chat.protocol.ChatRecord;
import chat.protocol.ChatTexts;
import chat.protocol.HistoryPage;
import chat.protocol.Msg;
import chat.protocol.PersonView;
import chat.protocol.Quote;
import chat.protocol.SessionView;
import chat.protocol.Wire;
import chat.server.db.Database;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

final class Router {
    private static final int MAX_AVATAR_BYTES = 512 * 1024;
    private static final Set<String> AVATAR_TYPES = Set.of("image/png", "image/jpeg");

    private final Database database;
    private final OnlineTable online;
    private final FileHub files;
    private final GroupHub groups;
    private final ScheduledExecutorService scheduler;
    private final AuthenticationLimits authentication = new AuthenticationLimits();
    private final PendingIds recallAhead = new PendingIds();
    private final PendingIds hideAhead = new PendingIds();

    Router(Database database, OnlineTable online, FileHub files, ScheduledExecutorService scheduler) {
        this.database = database;
        this.online = online;
        this.files = files;
        this.groups = new GroupHub(database, online, files, recallAhead);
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
            case "password" -> password(session, msg);
            case "avatar_set" -> avatarSet(session, msg);
            case "avatar_clear" -> avatarClear(session);
            case "refresh" -> refresh(session, msg);
            case "history" -> history(session, msg);
            case "history_page" -> historyPage(session, msg);
            case "read" -> read(session, msg);
            case "lookup" -> lookup(session, msg);
            case "add_friend" -> addFriend(session, msg);
            case "accept" -> accept(session, msg);
            case "reject" -> reject(session, msg);
            case "unfriend" -> unfriend(session, msg);
            case "chat" -> chat(session, msg);
            case "hide_message" -> hideMessage(session, msg.str("id"));
            case "recall_message" -> recallMessage(session, msg.str("id"));
            case "file_offer" -> fileOffer(session, msg);
            case "file_cancel" -> fileCancel(session, msg);
            case "file_accept" -> fileAccept(session, msg);
            case "group_create", "group_rename", "group_invite", "group_accept", "group_reject",
                    "group_leave", "group_kick", "group_admin", "group_disband", "group_hide",
                    "group_text", "group_file", "group_file_states", "group_open", "group_history",
                    "group_readers", "group_ding", "group_hide_message", "group_recall_message" ->
                    groups.handle(session, msg);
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
            if (messageId != null && !messageId.isEmpty() && groups.isGroupFile(messageId)) {
                groups.applyFileStatus(messageId, from, to, status, alertSender, alert);
                return;
            }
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
        if (!authentication.tryStart("register")) {
            authenticationBusy(session, "register_result");
            return;
        }
        Database.RegisterStatus status;
        try {
            status = database.register(msg.str("username"), msg.str("password"));
        } finally {
            authentication.finish();
        }
        boolean ok = status == Database.RegisterStatus.CREATED;
        String message = switch (status) {
            case EMPTY -> "用户名不能为空";
            case INVALID_NAME -> "用户名不能超过 64 个字符，首尾不能有空白";
            case EMPTY_PASSWORD -> "密码不能为空";
            case TAKEN -> "该用户名已被注册";
            case CREATED -> "注册成功";
        };
        Wire.send(session.out(), Msg.of("register_result").put("ok", ok).put("message", message));
    }

    private void login(Session session, Msg msg) throws SQLException, IOException {
        if (!authentication.tryStart("login")) {
            authenticationBusy(session, "login_result");
            return;
        }
        String username;
        try {
            username = database.authenticate(msg.str("username"), msg.str("password"), authentication::allowAccount);
            if (username != null) {
                authentication.resetAccount(username);
            }
        } finally {
            authentication.finish();
        }
        if (username == null) {
            Wire.send(session.out(), Msg.of("login_result")
                    .put("ok", false)
                    .put("message", "用户名或密码错误，请核对后稍后重试"));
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
        files.replay(session);
        session.scheduleLoginPing();
    }

    private void password(Session session, Msg msg) throws SQLException, IOException {
        if (!authentication.tryStart("password")) {
            authenticationBusy(session, "password_result");
            return;
        }
        Database.PasswordStatus status = null;
        try {
            String username = session.username();
            if (authentication.allowAccount(username)) {
                status = database.changePassword(username, msg.str("oldPassword"), msg.str("newPassword"));
                if (status == Database.PasswordStatus.CHANGED) {
                    authentication.resetAccount(username);
                }
            }
        } finally {
            authentication.finish();
        }
        if (status == null) {
            authenticationBusy(session, "password_result");
            return;
        }
        String message = switch (status) {
            case EMPTY -> "新密码不能为空";
            case WRONG -> "原密码错误";
            case CHANGED -> "";
        };
        Wire.send(session.out(), Msg.of("password_result")
                .put("ok", status == Database.PasswordStatus.CHANGED)
                .put("message", message));
    }

    private void authenticationBusy(Session session, String response) throws IOException {
        Wire.send(session.out(), Msg.of(response).put("ok", false).put("message", "操作过于频繁，请稍后重试"));
    }

    private void avatarSet(Session session, Msg msg) throws SQLException, IOException {
        String mime = msg.str("avatarMime");
        String data = msg.str("avatar");
        if (!AVATAR_TYPES.contains(mime)) {
            sendAvatarResult(session, false, "不支持的图片格式", Avatar.NONE);
            return;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(data);
        } catch (IllegalArgumentException ex) {
            sendAvatarResult(session, false, "不支持的图片格式", Avatar.NONE);
            return;
        }
        if (bytes.length > MAX_AVATAR_BYTES) {
            sendAvatarResult(session, false, "图片不能超过 512KB", Avatar.NONE);
            return;
        }
        database.setAvatar(session.username(), mime, bytes);
        Avatar avatar = new Avatar(mime, Base64.getEncoder().encodeToString(bytes));
        sendAvatarResult(session, true, "", avatar);
        pushAvatar(session.username(), avatar);
    }

    private void avatarClear(Session session) throws SQLException, IOException {
        database.clearAvatar(session.username());
        sendAvatarResult(session, true, "", Avatar.NONE);
        pushAvatar(session.username(), Avatar.NONE);
    }

    private static void sendAvatarResult(Session session, boolean ok, String message, Avatar avatar) throws IOException {
        Wire.send(session.out(), Msg.of("avatar_result")
                .put("ok", ok)
                .put("message", message)
                .put("avatarMime", avatar.mime())
                .put("avatar", avatar.data()));
    }

    private void pushAvatar(String username, Avatar avatar) throws SQLException {
        Msg notice = Msg.of("avatar")
                .put("username", username)
                .put("avatarMime", avatar.mime())
                .put("avatar", avatar.data());
        for (String peer : database.peers(username)) {
            online.send(peer, notice);
        }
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

    private void historyPage(Session session, Msg msg) throws SQLException, IOException {
        HistoryPage.Request request = HistoryPage.Request.read(msg);
        if (request == null) {
            return;
        }
        Msg result;
        if (request.group()) {
            result = groups.historyPage(session, request);
        } else {
            String peer = resolveUser(request.conversation());
            result = peer.isEmpty() ? request.result(false, false, false, false)
                    : database.historyPage(session.username(), peer, request);
        }
        Wire.send(session.out(), result);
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

    private void lookup(Session session, Msg msg) throws SQLException, IOException {
        String query = msg.str("username").trim();
        Database.Lookup found = database.lookup(session.username(), query);
        Avatar avatar = found.avatar();
        Wire.send(session.out(), Msg.of("lookup_result")
                .put("query", query)
                .put("status", found.status())
                .put("username", found.username())
                .put("color", found.color())
                .put("avatarMime", avatar.mime())
                .put("avatar", avatar.data()));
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

    private void unfriend(Session session, Msg msg) throws SQLException, IOException {
        String me = session.username();
        String other = resolveUser(msg.str("username"));
        if (other.isEmpty() || me.equals(other) || !database.unfriend(me, other)) {
            Wire.send(session.out(), Msg.of("unfriend_result")
                    .put("ok", false)
                    .put("username", other)
                    .put("message", "不是好友"));
            return;
        }
        Wire.send(session.out(), Msg.of("unfriend_result")
                .put("ok", true)
                .put("username", other)
                .put("message", ""));
        online.send(other, Msg.of("unfriended").put("username", me));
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
        if (recallAhead.claim(id, me)) {
            ChatRecord recalled = new ChatRecord(id, me, to, time, "recall", "", "", 0L, "", false);
            try {
                database.insert(recalled);
                database.fadeQuotes(id, me, to);
            } catch (SQLException ex) {
                sendChatFail(session, id, to);
                return;
            }
            Wire.send(session.out(), Msg.of("chat_ack").put("id", id).put("to", to).put("time", time));
            tellQuoteGone(me, to, id);
            return;
        }
        Quote quote = Quotes.direct(database, me, to, Quotes.read(msg));
        String pieces = Quotes.pieces(msg);
        ChatRecord record = new ChatRecord(id, me, to, time, "text", text, "", 0L, "", false, quote, pieces);
        try {
            database.insert(record);
            if (hideAhead.claim(id, me)) {
                database.hideMessage(me, id);
            }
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
                    .put("time", time)
                    .putQuote(quote, pieces));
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
        if (to.isEmpty() || filename.isEmpty() || length < 0 || !database.isFriend(me, to)) {
            Wire.send(session.out(), Msg.of("file_result").put("id", id).put("message", "未送达"));
            return;
        }
        long time = System.currentTimeMillis();
        if (recallAhead.claim(id, me)) {
            database.insert(new ChatRecord(id, me, to, time, "recall", "", "", 0L, "", false));
            database.fadeQuotes(id, me, to);
            Wire.send(session.out(), Msg.of("chat_ack").put("id", id).put("to", to).put("time", time));
            tellQuoteGone(me, to, id);
            return;
        }
        Quote quote = Quotes.direct(database, me, to, Quotes.read(msg));
        database.insert(new ChatRecord(id, me, to, time, "file", filename, filename, length, "waiting", false, quote, ""));
        if (hideAhead.claim(id, me)) {
            database.hideMessage(me, id);
        }
        Wire.send(session.out(), Msg.of("file_status")
                .put("id", id)
                .put("status", "waiting")
                .put("time", time)
                .put("to", to)
                .put("filename", filename)
                .put("length", length));
        files.offer(session, to, filename, length, id, time, "", quote);
    }

    private void hideMessage(Session session, String id) throws SQLException, IOException {
        String me = session.username();
        if (database.findMessage(id) == null) {
            hideAhead.hold(id, me);
            answer(session, "hide_result", id, true, "", 0L, "", "");
            return;
        }
        if (!database.hideMessage(me, id)) {
            answer(session, "hide_result", id, false, "不能删除", 0L, "", "");
            return;
        }
        answer(session, "hide_result", id, true, "", 0L, "", "");
    }

    private void recallMessage(Session session, String id) throws SQLException, IOException {
        String me = session.username();
        ChatRecord existing = database.findMessage(id);
        if (existing == null) {
            recallAhead.hold(id, me);
            answer(session, "recall_result", id, true, "", 0L, me, "");
            return;
        }
        boolean file = "file".equals(existing.kind());
        String error = database.recallMessage(me, id, System.currentTimeMillis());
        if (error == null) {
            recallAhead.hold(id, me);
            answer(session, "recall_result", id, true, "", 0L, me, existing.to());
            return;
        }
        if (!error.isEmpty()) {
            answer(session, "recall_result", id, false, error, existing.time(), existing.from(), existing.to());
            return;
        }
        if (file) {
            files.stop(id);
        }
        ChatRecord next = database.findMessage(id);
        long time = next == null ? existing.time() : next.time();
        String to = existing.to();
        database.fadeQuotes(id, me, to);
        answer(session, "recall_result", id, true, "", time, me, to);
        if (!me.equals(to) && !database.isHidden(to, id)) {
            online.send(to, Msg.of("recalled").put("id", id).put("from", me).put("time", time));
        }
        tellQuoteGone(me, to, id);
    }

    private void tellQuoteGone(String left, String right, String id) {
        Msg notice = Msg.of("quote_gone").put("id", id).put("from", left).put("to", right);
        online.send(left, notice);
        if (!left.equals(right)) {
            online.send(right, notice);
        }
    }

    private static void answer(Session session, String type, String id, boolean ok, String message, long time,
                               String from, String to) throws IOException {
        Wire.send(session.out(), Msg.of(type)
                .put("id", id == null ? "" : id)
                .put("ok", ok)
                .put("message", message == null ? "" : message)
                .put("time", time)
                .put("from", from == null ? "" : from)
                .put("to", to == null ? "" : to));
    }

    private void fileCancel(Session session, Msg msg) throws SQLException {
        files.cancel(session, msg.str("id"));
    }

    private void fileAccept(Session session, Msg msg) throws SQLException, IOException {
        files.accept(session, resolveUser(msg.str("from")), msg.str("id"));
    }

    private void offline(String username) {
        broadcast(username, false);
        files.onUserLeft(username);
    }

    private void broadcast(String username, boolean onlineNow) {
        try {
            Set<String> peers = new LinkedHashSet<>(database.peers(username));
            peers.addAll(groups.companions(username));
            peers.remove(username);
            Msg presence = Msg.of("presence").put("username", username).put("online", onlineNow);
            for (String peer : peers) {
                online.send(peer, presence);
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        }
    }

    private Msg snapshot(String type, String username) throws SQLException {
        List<PersonView> friends = new ArrayList<>();
        for (String name : database.friendsOf(username)) {
            friends.add(person(name));
        }
        List<PersonView> requests = new ArrayList<>();
        for (String name : database.requestsTo(username)) {
            requests.add(person(name));
        }
        List<PersonView> outgoing = new ArrayList<>();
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
                    seed.unread(),
                    database.avatarOf(seed.username())));
        }
        Avatar avatar = database.avatarOf(username);
        return Msg.of(type)
                .put("ok", true)
                .put("historyPages", true)
                .put("message", "")
                .put("color", database.colorOf(username))
                .put("avatarMime", avatar.mime())
                .put("avatar", avatar.data())
                .putFriends(friends)
                .putPeople("requests", requests)
                .putPeople("outgoing", outgoing)
                .putSessions(sessions)
                .putGroups(groups.views(username));
    }

    private PersonView person(String username) throws SQLException {
        return new PersonView(
                username,
                online.isOnline(username),
                database.colorOf(username),
                database.avatarOf(username));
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
