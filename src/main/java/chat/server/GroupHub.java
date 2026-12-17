package chat.server;

import chat.protocol.ChatRecord;
import chat.protocol.ChatTexts;
import chat.protocol.GroupLine;
import chat.protocol.GroupMember;
import chat.protocol.GroupView;
import chat.protocol.HistoryPage;
import chat.protocol.Quote;
import chat.protocol.Msg;
import chat.protocol.Wire;
import chat.server.db.Database;
import chat.server.db.GroupDatabase;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class GroupHub {
    private static final int NAME_LIMIT = 32;

    private final Database database;
    private final GroupDatabase groups;
    private final OnlineTable online;
    private final FileHub files;
    private final PendingIds recallAhead;

    GroupHub(Database database, OnlineTable online, FileHub files, PendingIds recallAhead) {
        this.database = database;
        this.groups = new GroupDatabase(database);
        this.online = online;
        this.files = files;
        this.recallAhead = recallAhead;
    }

    List<String> companions(String username) throws SQLException {
        return groups.companions(username);
    }

    void handle(Session session, Msg msg) throws SQLException, IOException {
        switch (msg.type()) {
            case "group_create" -> create(session, msg.str("name"));
            case "group_rename" -> rename(session, msg.str("groupId"), msg.str("name"));
            case "group_invite" -> invite(session, msg.str("groupId"), msg.str("username"));
            case "group_accept" -> accept(session, msg.str("groupId"));
            case "group_reject" -> reject(session, msg.str("groupId"));
            case "group_leave" -> leave(session, msg.str("groupId"));
            case "group_kick" -> kick(session, msg.str("groupId"), msg.str("username"));
            case "group_admin" -> admin(session, msg.str("groupId"), msg.str("username"), msg.bool("admin"));
            case "group_disband" -> disband(session, msg.str("groupId"));
            case "group_hide" -> hide(session, msg.str("groupId"));
            case "group_text" -> text(session, msg);
            case "group_file" -> file(session, msg);
            case "group_hide_message" -> hideMessage(session, msg.str("groupId"), msg.str("id"));
            case "group_recall_message" -> recallMessage(session, msg.str("groupId"), msg.str("id"));
            case "group_file_states" -> fileStates(session, msg.str("id"));
            case "group_open" -> open(session, msg.str("groupId"));
            case "group_history" -> history(session, msg.str("groupId"));
            case "group_readers" -> readers(session, msg.str("id"));
            case "group_ding" -> ding(session, msg.str("id"));
            default -> {
            }
        }
    }

    List<GroupView> views(String username) throws SQLException {
        List<GroupView> views = new ArrayList<>();
        for (String id : groups.visibleGroups(username)) {
            GroupView view = view(username, id);
            if (view != null) {
                views.add(view);
            }
        }
        return views;
    }

    private void create(Session session, String raw) throws SQLException, IOException {
        String name = cleanName(raw);
        if (name == null) {
            if (raw != null && raw.trim().codePointCount(0, raw.trim().length()) > NAME_LIMIT) {
                fail(session, "群名不能超过32字");
            }
            return;
        }
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        groups.create(id, session.username(), name, now);
        sendView(session.username(), id);
    }

    private void rename(Session session, String groupId, String raw) throws SQLException, IOException {
        String name = cleanName(raw);
        if (name == null) {
            if (raw != null && !raw.trim().isEmpty()) {
                fail(session, "群名不能超过32字");
            }
            return;
        }
        GroupDatabase.Seat seat = requireManager(session, groupId);
        if (seat == null) {
            return;
        }
        if (!groups.rename(groupId, name)) {
            fail(session, "群已解散");
            return;
        }
        note(groupId, session.username(), "群名改为" + name);
        publish(groupId);
    }

    private void invite(Session session, String groupId, String raw) throws SQLException, IOException {
        GroupDatabase.Seat seat = requireManager(session, groupId);
        if (seat == null) {
            return;
        }
        String other = database.findUser(raw);
        if (other == null) {
            fail(session, "只能邀请好友");
            return;
        }
        if (session.username().equals(other)) {
            fail(session, "不能邀请自己");
            return;
        }
        if (!database.isFriend(session.username(), other)) {
            fail(session, "只能邀请好友");
            return;
        }
        GroupDatabase.Seat theirs = groups.seat(groupId, other);
        if (theirs != null && theirs.left() == 0) {
            fail(session, "已在群里");
            return;
        }
        String groupName = groups.name(groupId);
        String messageId = UUID.randomUUID().toString();
        if (!groups.invite(groupId, session.username(), other, messageId)) {
            fail(session, "已发送过邀请");
            return;
        }
        ChatRecord card = database.insert(new ChatRecord(
                messageId,
                session.username(),
                other,
                System.currentTimeMillis(),
                "group_invite",
                "邀请你加入" + groupName,
                groupId,
                0L,
                "pending",
                false));
        deliverCard(card);
    }

    private void accept(Session session, String groupId) throws SQLException, IOException {
        String me = session.username();
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        String messageId = groups.takeInvite(groupId, me);
        if (messageId == null) {
            fail(session, "邀请不存在");
            return;
        }
        long now = System.currentTimeMillis();
        groups.join(groupId, me, now);
        database.updateFileStatus(messageId, "accepted");
        ChatRecord existing = findCard(messageId);
        String inviter = existing == null ? "" : existing.from();
        if (!inviter.isEmpty()) {
            ChatRecord reply = database.insert(new ChatRecord(
                    UUID.randomUUID().toString(),
                    me,
                    inviter,
                    now,
                    "group_reply",
                    ChatTexts.ACCEPTED,
                    groupId,
                    0L,
                    "",
                    false));
            deliverCard(reply);
        }
        note(groupId, me, me + "加入了群");
        publish(groupId);
        sendView(me, groupId);
    }

    private void reject(Session session, String groupId) throws SQLException, IOException {
        String me = session.username();
        String messageId = groups.takeInvite(groupId, me);
        if (messageId == null) {
            fail(session, "邀请不存在");
            return;
        }
        database.updateFileStatus(messageId, "rejected");
        ChatRecord existing = findCard(messageId);
        String inviter = existing == null ? "" : existing.from();
        if (!inviter.isEmpty()) {
            ChatRecord reply = database.insert(new ChatRecord(
                    UUID.randomUUID().toString(),
                    me,
                    inviter,
                    System.currentTimeMillis(),
                    "group_reply",
                    ChatTexts.REJECTED,
                    groupId,
                    0L,
                    "",
                    false));
            deliverCard(reply);
        }
    }

    private void leave(Session session, String groupId) throws SQLException, IOException {
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null) {
            fail(session, "没有权限");
            return;
        }
        if ("owner".equals(seat.role())) {
            fail(session, "群主不能退出");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        groups.leave(groupId, session.username(), System.currentTimeMillis());
        releaseFiles(groupId, session.username());
        gone(session.username(), groupId);
        note(groupId, session.username(), session.username() + "退出了群");
        publish(groupId);
    }

    private void kick(Session session, String groupId, String raw) throws SQLException, IOException {
        GroupDatabase.Seat seat = requireManager(session, groupId);
        if (seat == null) {
            return;
        }
        String other = database.findUser(raw);
        GroupDatabase.Seat target = other == null ? null : current(other, groupId);
        if (target == null || session.username().equals(other)) {
            fail(session, "不能移出该成员");
            return;
        }
        boolean owner = "owner".equals(seat.role());
        if (!owner && !"member".equals(target.role())) {
            fail(session, "不能移出该成员");
            return;
        }
        groups.leave(groupId, other, System.currentTimeMillis());
        releaseFiles(groupId, other);
        gone(other, groupId);
        note(groupId, session.username(), other + "被移出群");
        publish(groupId);
    }

    private void admin(Session session, String groupId, String raw, boolean grant) throws SQLException, IOException {
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null || !"owner".equals(seat.role())) {
            fail(session, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        String other = database.findUser(raw);
        GroupDatabase.Seat target = other == null ? null : current(other, groupId);
        if (target == null || "owner".equals(target.role())) {
            fail(session, "没有权限");
            return;
        }
        String role = grant ? "admin" : "member";
        if (role.equals(target.role())) {
            return;
        }
        groups.setRole(groupId, other, role);
        note(groupId, session.username(), other + (grant ? "成为管理员" : "不再是管理员"));
        publish(groupId);
    }

    private void disband(Session session, String groupId) throws SQLException, IOException {
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null || !"owner".equals(seat.role())) {
            fail(session, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        groups.disband(groupId);
        note(groupId, session.username(), "群已解散");
        publish(groupId);
    }

    private void hide(Session session, String groupId) throws SQLException, IOException {
        if (!groups.disbanded(groupId)) {
            fail(session, "群还没有解散");
            return;
        }
        if (!groups.hide(groupId, session.username())) {
            fail(session, "没有权限");
            return;
        }
        gone(session.username(), groupId);
    }

    private void text(Session session, Msg msg) throws SQLException, IOException {
        String groupId = msg.str("groupId");
        String id = msg.str("id");
        String text = msg.str("text");
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null) {
            fail(session, "没有权限", id);
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散", id);
            return;
        }
        if (text == null || text.isEmpty()) {
            return;
        }
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID().toString();
        }
        long time = System.currentTimeMillis();
        if (recallAhead.claim(id, session.username())) {
            GroupDatabase.StoredLine recalled = groups.insertLine(
                    id, groupId, session.username(), time, "recall", "", "");
            groups.fadeQuotes(groupId, id);
            broadcastLine(groupId, recalled, "");
            publish(groupId);
            tellQuoteGone(groupId, id);
            return;
        }
        Quote quote = Quotes.room(groups, groupId, Quotes.read(msg));
        String pieces = Quotes.pieces(msg);
        GroupDatabase.StoredLine stored = groups.insertLine(
                id, groupId, session.username(), time, "text", text, "", quote, pieces);
        broadcastLine(groupId, stored, "");
        publish(groupId);
    }

    private void file(Session session, Msg msg) throws SQLException, IOException {
        String groupId = msg.str("groupId");
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null) {
            fail(session, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        String name = FileHub.baseName(msg.str("filename"));
        long length = msg.lng("length");
        if (name.isEmpty() || length < 0) {
            fail(session, "未送达");
            return;
        }
        String id = msg.str("id");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
        }
        long time = System.currentTimeMillis();
        if (recallAhead.claim(id, session.username())) {
            GroupDatabase.StoredLine recalled = groups.insertLine(
                    id, groupId, session.username(), time, "recall", "", "");
            groups.fadeQuotes(groupId, id);
            broadcastLine(groupId, recalled, "");
            publish(groupId);
            tellQuoteGone(groupId, id);
            return;
        }
        Quote quote = Quotes.room(groups, groupId, Quotes.read(msg));
        List<String> recipients = new ArrayList<>();
        for (GroupDatabase.Seat member : groups.seats(groupId)) {
            if (member.left() != 0 || member.hidden() || session.username().equals(member.username())) {
                continue;
            }
            recipients.add(member.username());
        }
        groups.insertFile(id, groupId, session.username(), time, name, length, recipients, quote);
        for (String recipient : recipients) {
            files.offer(session, recipient, name, length, id, time, groupId);
        }
        pushFile(groupId, id);
    }

    private void fileStates(Session session, String id) throws SQLException, IOException {
        GroupDatabase.StoredLine stored = groups.line(id);
        if (stored == null || !"file".equals(stored.kind()) || !session.username().equals(stored.from())) {
            return;
        }
        String groupId = groups.groupOfLine(id);
        if (current(session.username(), groupId) == null) {
            return;
        }
        List<String> people = new ArrayList<>();
        List<String> statuses = new ArrayList<>();
        for (GroupDatabase.FileState state : groups.fileStates(id)) {
            people.add(state.username());
            statuses.add(state.status());
        }
        Wire.send(session.out(), Msg.of("group_file_states_result")
                .put("id", id)
                .put("filename", groups.fileName(id))
                .putNames("people", people)
                .putNames("statuses", statuses));
    }

    void applyFileStatus(String messageId, String from, String to, String status, boolean alertSender, String alert)
            throws SQLException {
        groups.setFileState(messageId, to, status);
        pushFile(groups.groupOfLine(messageId), messageId);
        if (alertSender && alert != null && !alert.isEmpty()) {
            online.send(from, Msg.of("file_result").put("message", alert).put("id", messageId == null ? "" : messageId));
        }
    }

    boolean isGroupFile(String messageId) throws SQLException {
        return groups.isGroupFile(messageId);
    }

    private void releaseFiles(String groupId, String username) throws SQLException {
        files.dropMember(groupId, username);
        for (String id : groups.takeWaiting(groupId, username)) {
            pushFile(groupId, id);
        }
    }

    private void pushFile(String groupId, String messageId) throws SQLException {
        GroupDatabase.StoredLine stored = groups.line(messageId);
        if (stored == null || groupId == null || groupId.isEmpty()) {
            return;
        }
        if (!groups.isHidden(stored.from(), messageId)) {
            online.send(stored.from(), Msg.of("group_line")
                    .put("groupId", groupId)
                    .putLines(List.of(groups.toLine(stored, stored.from()))));
        }
        for (GroupDatabase.FileState state : groups.fileStates(messageId)) {
            if (groups.isHidden(state.username(), messageId)) {
                continue;
            }
            online.send(state.username(), Msg.of("group_line")
                    .put("groupId", groupId)
                    .putLines(List.of(groups.toLine(stored, state.username()))));
        }
        publish(groupId);
    }

    private void open(Session session, String groupId) throws SQLException, IOException {
        if (current(session.username(), groupId) == null) {
            return;
        }
        groups.touchRead(groupId, session.username(), System.currentTimeMillis());
        List<String> fresh = groups.markTexts(groupId, session.username());
        for (String id : fresh) {
            GroupDatabase.StoredLine stored = groups.line(id);
            if (stored == null) {
                continue;
            }
            online.send(stored.from(), Msg.of("group_receipt")
                    .put("groupId", groupId)
                    .put("id", id)
                    .put("unread", groups.unreadCount(id)));
        }
        sendView(session.username(), groupId);
    }

    private void history(Session session, String groupId) throws SQLException, IOException {
        if (current(session.username(), groupId) == null) {
            return;
        }
        List<GroupLine> lines = new ArrayList<>();
        for (GroupDatabase.StoredLine stored : groups.history(groupId, session.username())) {
            lines.add(groups.toLine(stored, session.username()));
        }
        Wire.send(session.out(), Msg.of("group_history_result").put("groupId", groupId).putLines(lines));
    }

    Msg historyPage(Session session, HistoryPage.Request request) throws SQLException {
        if (current(session.username(), request.conversation()) == null) {
            return request.result(false, false, false, false);
        }
        return groups.historyPage(session.username(), request);
    }

    private void readers(Session session, String id) throws SQLException, IOException {
        String groupId = groups.groupOfLine(id);
        GroupDatabase.StoredLine stored = groups.line(id);
        if (stored == null || current(session.username(), groupId) == null || !session.username().equals(stored.from())) {
            return;
        }
        Wire.send(session.out(), Msg.of("group_readers_result")
                .put("id", id)
                .putNames("read", groups.readers(id, true))
                .putNames("unread", groups.readers(id, false)));
    }

    private void ding(Session session, String id) throws SQLException, IOException {
        String groupId = groups.groupOfLine(id);
        GroupDatabase.StoredLine stored = groups.line(id);
        if (stored == null || !"text".equals(stored.kind()) || !session.username().equals(stored.from())) {
            fail(session, "没有权限");
            return;
        }
        if (current(session.username(), groupId) == null) {
            fail(session, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        long now = System.currentTimeMillis();
        List<String> unread = groups.readers(id, false);
        List<GroupLine> mine = new ArrayList<>();
        for (String username : unread) {
            GroupDatabase.StoredLine ding = groups.insertLine(
                    UUID.randomUUID().toString(), groupId, session.username(), now, "ding", "提醒你查看", username);
            GroupLine line = groups.toLine(ding, "");
            mine.add(line);
            online.send(username, Msg.of("group_line").put("groupId", groupId).putLines(List.of(line)));
            sendView(username, groupId);
        }
        if (!mine.isEmpty()) {
            online.send(session.username(), Msg.of("group_line").put("groupId", groupId).putLines(mine));
            sendView(session.username(), groupId);
        }
        Wire.send(session.out(), Msg.of("group_ding_result").put("id", id).put("count", unread.size()));
    }

    private GroupDatabase.Seat requireManager(Session session, String groupId) throws SQLException, IOException {
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null) {
            fail(session, "没有权限");
            return null;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return null;
        }
        if (!"owner".equals(seat.role()) && !"admin".equals(seat.role())) {
            fail(session, "没有权限");
            return null;
        }
        return seat;
    }

    private GroupDatabase.Seat current(String username, String groupId) throws SQLException {
        GroupDatabase.Seat seat = groups.seat(groupId, username);
        if (seat == null || seat.left() != 0 || seat.hidden()) {
            return null;
        }
        return seat;
    }

    private void note(String groupId, String from, String body) throws SQLException, IOException {
        GroupDatabase.StoredLine stored = groups.insertLine(
                UUID.randomUUID().toString(), groupId, from, System.currentTimeMillis(), "system", body, "");
        broadcastLine(groupId, stored, "");
    }

    private void broadcastLine(String groupId, GroupDatabase.StoredLine stored, String only) throws SQLException, IOException {
        GroupLine line = groups.toLine(stored, "");
        for (GroupDatabase.Seat seat : groups.seats(groupId)) {
            if (seat.left() != 0 || seat.hidden()) {
                continue;
            }
            if (!only.isEmpty() && !only.equals(seat.username())) {
                continue;
            }
            if (groups.isHidden(seat.username(), stored.id())) {
                continue;
            }
            online.send(seat.username(), Msg.of("group_line").put("groupId", groupId).putLines(List.of(line)));
        }
    }

    private void publish(String groupId) throws SQLException {
        for (GroupDatabase.Seat seat : groups.seats(groupId)) {
            if (seat.left() != 0 || seat.hidden()) {
                continue;
            }
            sendView(seat.username(), groupId);
        }
    }

    private void sendView(String username, String groupId) throws SQLException {
        GroupView view = view(username, groupId);
        if (view != null) {
            online.send(username, Msg.of("group_state").putGroup(view));
        }
    }

    private void gone(String username, String groupId) {
        online.send(username, Msg.of("group_gone").put("groupId", groupId));
    }

    private GroupView view(String username, String groupId) throws SQLException {
        GroupDatabase.Seat mine = current(username, groupId);
        if (mine == null) {
            return null;
        }
        List<GroupMember> members = new ArrayList<>();
        for (GroupDatabase.Seat seat : groups.seats(groupId)) {
            if (seat.left() != 0 || seat.hidden()) {
                continue;
            }
            members.add(new GroupMember(
                    seat.username(),
                    seat.role(),
                    online.isOnline(seat.username()),
                    database.colorOf(seat.username()),
                    database.avatarOf(seat.username())));
        }
        GroupDatabase.StoredLine last = groups.lastLine(groupId, username);
        String preview = last == null ? "" : previewOf(last, username);
        long time = last == null ? mine.joined() : last.time();
        return new GroupView(
                groupId,
                groups.name(groupId),
                mine.role(),
                groups.disbanded(groupId),
                preview,
                time,
                groups.badge(groupId, username),
                members);
    }

    private void deliverCard(ChatRecord card) {
        Msg msg = Msg.of("direct_card").putCard(card);
        online.send(card.from(), msg);
        if (!card.from().equals(card.to())) {
            online.send(card.to(), msg);
        }
    }

    private ChatRecord findCard(String id) throws SQLException {
        return database.findMessage(id);
    }

    private void hideMessage(Session session, String groupId, String id) throws SQLException, IOException {
        if (current(session.username(), groupId) == null) {
            answer(session, "group_hide_result", id, false, "没有权限");
            return;
        }
        if (!groups.hideLine(session.username(), groupId, id)) {
            answer(session, "group_hide_result", id, false, "不能删除");
            return;
        }
        answer(session, "group_hide_result", id, true, "");
        sendView(session.username(), groupId);
    }

    private void recallMessage(Session session, String groupId, String id) throws SQLException, IOException {
        String me = session.username();
        GroupDatabase.StoredLine stored = groups.line(id);
        if (stored == null) {
            if (current(me, groupId) == null) {
                answer(session, "group_recall_result", id, false, "没有权限");
                return;
            }
            if (groups.disbanded(groupId)) {
                answer(session, "group_recall_result", id, false, "群已解散");
                return;
            }
            recallAhead.hold(id, me);
            answer(session, "group_recall_result", id, true, "");
            return;
        }
        String owner = groups.groupOfLine(id);
        if (groupId == null || groupId.isEmpty()) {
            groupId = owner;
        }
        if (!groupId.equals(owner) || current(me, groupId) == null) {
            answer(session, "group_recall_result", id, false, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            answer(session, "group_recall_result", id, false, "群已解散");
            return;
        }
        if (!me.equals(stored.from())) {
            answer(session, "group_recall_result", id, false, "不能撤回");
            return;
        }
        if ("recall".equals(stored.kind())) {
            answer(session, "group_recall_result", id, true, "");
            return;
        }
        if (!"text".equals(stored.kind()) && !"file".equals(stored.kind())) {
            answer(session, "group_recall_result", id, false, "不能撤回");
            return;
        }
        long now = System.currentTimeMillis();
        if (stored.time() <= 0 || now - stored.time() > ChatTexts.RECALL_MS) {
            answer(session, "group_recall_result", id, false, "已超过两分钟");
            return;
        }
        groups.markRecall(id);
        files.stop(id);
        groups.fadeQuotes(groupId, id);
        GroupDatabase.StoredLine next = groups.line(id);
        if (next != null) {
            broadcastLine(groupId, next, "");
        }
        publish(groupId);
        answer(session, "group_recall_result", id, true, "");
        tellQuoteGone(groupId, id);
    }

    private void tellQuoteGone(String groupId, String id) throws SQLException {
        Msg notice = Msg.of("quote_gone").put("id", id).put("groupId", groupId);
        for (GroupDatabase.Seat seat : groups.seats(groupId)) {
            if (seat.left() != 0 || seat.hidden()) {
                continue;
            }
            online.send(seat.username(), notice);
        }
    }

    private static void answer(Session session, String type, String id, boolean ok, String message) throws IOException {
        Wire.send(session.out(), Msg.of(type)
                .put("id", id == null ? "" : id)
                .put("ok", ok)
                .put("message", message == null ? "" : message));
    }

    private static void fail(Session session, String message) throws IOException {
        fail(session, message, "");
    }

    private static void fail(Session session, String message, String id) throws IOException {
        Msg msg = Msg.of("group_fail").put("message", message);
        if (id != null && !id.isEmpty()) {
            msg.put("id", id);
        }
        Wire.send(session.out(), msg);
    }

    private static String previewOf(GroupDatabase.StoredLine line, String viewer) {
        if ("recall".equals(line.kind())) {
            return ChatTexts.notice(line.from(), viewer.equals(line.from()));
        }
        if ("ding".equals(line.kind()) && viewer.equals(line.from()) && !line.target().isEmpty()) {
            return "提醒" + line.target() + "查看";
        }
        if ("file".equals(line.kind())) {
            return "[文件] " + line.body();
        }
        if ("text".equals(line.kind()) && chat.protocol.Transcript.parse(line.body()) != null) {
            return "聊天记录";
        }
        return line.body();
    }

    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > NAME_LIMIT) {
            return null;
        }
        return name;
    }
}
