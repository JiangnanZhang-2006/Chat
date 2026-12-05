package qq.server;

import qq.protocol.ChatRecord;
import qq.protocol.ChatTexts;
import qq.protocol.GroupLine;
import qq.protocol.GroupMember;
import qq.protocol.GroupView;
import qq.protocol.Msg;
import qq.protocol.Wire;
import qq.server.db.Database;
import qq.server.db.GroupDatabase;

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

    GroupHub(Database database, OnlineTable online) {
        this.database = database;
        this.groups = new GroupDatabase(database);
        this.online = online;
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
            case "group_text" -> text(session, msg.str("groupId"), msg.str("id"), msg.str("text"));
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

    private void text(Session session, String groupId, String id, String text) throws SQLException, IOException {
        GroupDatabase.Seat seat = current(session.username(), groupId);
        if (seat == null) {
            fail(session, "没有权限");
            return;
        }
        if (groups.disbanded(groupId)) {
            fail(session, "群已解散");
            return;
        }
        if (text == null || text.isEmpty()) {
            return;
        }
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID().toString();
        }
        GroupDatabase.StoredLine stored = groups.insertLine(
                id, groupId, session.username(), System.currentTimeMillis(), "text", text, "");
        broadcastLine(groupId, stored, "");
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
            lines.add(groups.toLine(stored));
        }
        Wire.send(session.out(), Msg.of("group_history_result").put("groupId", groupId).putLines(lines));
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
            GroupLine line = groups.toLine(ding);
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
        GroupLine line = groups.toLine(stored);
        for (GroupDatabase.Seat seat : groups.seats(groupId)) {
            if (seat.left() != 0 || seat.hidden()) {
                continue;
            }
            if (!only.isEmpty() && !only.equals(seat.username())) {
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

    private static void fail(Session session, String message) throws IOException {
        Wire.send(session.out(), Msg.of("group_fail").put("message", message));
    }

    private static String previewOf(GroupDatabase.StoredLine line, String viewer) {
        if ("ding".equals(line.kind()) && viewer.equals(line.from()) && !line.target().isEmpty()) {
            return "提醒" + line.target() + "查看";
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
