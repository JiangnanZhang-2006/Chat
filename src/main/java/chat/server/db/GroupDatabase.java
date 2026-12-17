package chat.server.db;

import chat.protocol.GroupLine;
import chat.protocol.HistoryPage;
import chat.protocol.Msg;
import chat.protocol.PieceQuotes;
import chat.protocol.Quote;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class GroupDatabase {
    private static final int BATCH_SIZE = 256;
    private static final String FILE_VISIBLE =
            " AND (kind <> 'file' OR from_username = ? OR EXISTS ("
                    + "SELECT 1 FROM group_file_state s WHERE s.message_id = group_message.id AND s.username = ?)) ";
    private static final String NOT_HIDDEN =
            " AND NOT EXISTS (SELECT 1 FROM group_message_hide h WHERE h.message_id = group_message.id AND h.username = ?) ";
    private static final String VISIBLE_HISTORY =
            "SELECT id, group_id, from_username, time_ms, kind, body, target_username, quote_id, quote_name, "
                    + "quote_text, quote_gone, piece_quotes FROM group_message "
                    + "WHERE group_id = ? AND (target_username IS NULL OR target_username = ? "
                    + "OR (kind = 'ding' AND from_username = ?)) " + FILE_VISIBLE + NOT_HIDDEN;

    public record Seat(String username, String role, long joined, long left, boolean hidden, long lastRead) {
    }

    public record StoredLine(String id, String from, long time, String kind, String body, String target, Quote quote,
                             String pieces) {
        public StoredLine(String id, String from, long time, String kind, String body, String target) {
            this(id, from, time, kind, body, target, Quote.NONE, "");
        }

        public StoredLine {
            if (quote == null) {
                quote = Quote.NONE;
            }
            if (pieces == null) {
                pieces = "";
            }
        }
    }

    public record FileState(String username, String status) {
    }

    private final Database database;

    public GroupDatabase(Database database) {
        this.database = database;
    }

    public void create(String id, String owner, String name, long now) throws SQLException {
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                insertGroup(connection, id, owner, name);
                insertMember(connection, id, owner, "owner", now);
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public boolean rename(String id, String name) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE chat_group SET name = ? WHERE id = ? AND disbanded = 0")) {
            statement.setString(1, name);
            statement.setString(2, id);
            return statement.executeUpdate() == 1;
        }
    }

    public String name(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT name FROM chat_group WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return "";
                }
                return rs.getString("name");
            }
        }
    }

    public boolean disbanded(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT disbanded FROM chat_group WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getInt("disbanded") == 1;
            }
        }
    }

    public boolean exists(String id) throws SQLException {
        return !name(id).isEmpty();
    }

    public void disband(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE chat_group SET disbanded = 1 WHERE id = ?")) {
            statement.setString(1, id);
            statement.executeUpdate();
        }
    }

    public Seat seat(String groupId, String username) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username, role, joined_ms, left_ms, hidden, last_read_ms FROM group_member "
                             + "WHERE group_id = ? AND username = ?")) {
            statement.setString(1, groupId);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return readSeat(rs);
            }
        }
    }

    public List<Seat> seats(String groupId) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username, role, joined_ms, left_ms, hidden, last_read_ms FROM group_member "
                             + "WHERE group_id = ? ORDER BY joined_ms, username")) {
            statement.setString(1, groupId);
            try (ResultSet rs = statement.executeQuery()) {
                List<Seat> seats = new ArrayList<>();
                while (rs.next()) {
                    seats.add(readSeat(rs));
                }
                return seats;
            }
        }
    }

    public List<String> companions(String username) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT DISTINCT other.username FROM group_member mine "
                             + "JOIN group_member other ON other.group_id = mine.group_id "
                             + "WHERE mine.username = ? AND mine.left_ms IS NULL AND mine.hidden = 0 "
                             + "AND other.left_ms IS NULL AND other.hidden = 0 AND other.username <> ?")) {
            statement.setString(1, username);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                List<String> names = new ArrayList<>();
                while (rs.next()) {
                    names.add(rs.getString("username"));
                }
                return names;
            }
        }
    }

    public List<String> visibleGroups(String username) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT group_id FROM group_member WHERE username = ? AND left_ms IS NULL AND hidden = 0")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                List<String> ids = new ArrayList<>();
                while (rs.next()) {
                    ids.add(rs.getString("group_id"));
                }
                return ids;
            }
        }
    }

    public void join(String groupId, String username, long now) throws SQLException {
        Seat existing = seat(groupId, username);
        try (Connection connection = database.connect()) {
            if (existing == null) {
                insertMember(connection, groupId, username, "member", now);
                return;
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE group_member SET role = 'member', joined_ms = ?, left_ms = NULL, hidden = 0 "
                            + "WHERE group_id = ? AND username = ?")) {
                statement.setLong(1, now);
                statement.setString(2, groupId);
                statement.setString(3, username);
                statement.executeUpdate();
            }
        }
    }

    public void setRole(String groupId, String username, String role) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_member SET role = ? WHERE group_id = ? AND username = ? AND left_ms IS NULL")) {
            statement.setString(1, role);
            statement.setString(2, groupId);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public void leave(String groupId, String username, long now) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_member SET left_ms = ? WHERE group_id = ? AND username = ? AND left_ms IS NULL")) {
            statement.setLong(1, now);
            statement.setString(2, groupId);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public boolean hide(String groupId, String username) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_member SET hidden = 1 WHERE group_id = ? AND username = ? AND left_ms IS NULL")) {
            statement.setString(1, groupId);
            statement.setString(2, username);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean invite(String groupId, String from, String to, String messageId) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO group_invite (group_id, from_username, to_username, message_id) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, groupId);
            statement.setString(2, from);
            statement.setString(3, to);
            statement.setString(4, messageId);
            statement.executeUpdate();
            return true;
        } catch (SQLException ex) {
            if (isDuplicate(ex)) {
                return false;
            }
            throw ex;
        }
    }

    public String takeInvite(String groupId, String to) throws SQLException {
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                String messageId;
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT message_id FROM group_invite WHERE group_id = ? AND to_username = ?")) {
                    statement.setString(1, groupId);
                    statement.setString(2, to);
                    try (ResultSet rs = statement.executeQuery()) {
                        if (!rs.next()) {
                            connection.rollback();
                            return null;
                        }
                        messageId = rs.getString("message_id");
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM group_invite WHERE group_id = ? AND to_username = ?")) {
                    statement.setString(1, groupId);
                    statement.setString(2, to);
                    statement.executeUpdate();
                }
                connection.commit();
                return messageId;
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public StoredLine insertLine(String id, String groupId, String from, long time, String kind, String body, String target)
            throws SQLException {
        return insertLine(id, groupId, from, time, kind, body, target, Quote.NONE, "");
    }

    public StoredLine insertLine(String id, String groupId, String from, long time, String kind, String body,
                                 String target, Quote quote, String pieces) throws SQLException {
        Quote value = quote == null ? Quote.NONE : quote;
        String nested = pieces == null ? "" : pieces;
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO group_message (id, group_id, from_username, time_ms, kind, body, target_username, "
                             + "quote_id, quote_name, quote_text, quote_gone, piece_quotes) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, id);
            statement.setString(2, groupId);
            statement.setString(3, from);
            statement.setLong(4, time);
            statement.setString(5, kind);
            statement.setString(6, body);
            if (target == null || target.isEmpty()) {
                statement.setNull(7, Types.VARCHAR);
            } else {
                statement.setString(7, target);
            }
            bindQuote(statement, 8, value);
            statement.setString(12, nested.isEmpty() ? null : nested);
            statement.executeUpdate();
            return new StoredLine(id, from, time, kind, body, target == null ? "" : target, value, nested);
        }
    }

    public StoredLine line(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, group_id, from_username, time_ms, kind, body, target_username, quote_id, quote_name, quote_text, quote_gone, piece_quotes FROM group_message WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return readLine(rs);
            }
        }
    }

    public boolean hideLine(String username, String groupId, String id) throws SQLException {
        StoredLine stored = line(id);
        if (stored == null || username == null || username.isEmpty() || groupId == null || !groupId.equals(groupOfLine(id))) {
            return false;
        }
        if (!"text".equals(stored.kind()) && !"file".equals(stored.kind())) {
            return false;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT IGNORE INTO group_message_hide (username, message_id) VALUES (?, ?)")) {
            statement.setString(1, username);
            statement.setString(2, id);
            statement.executeUpdate();
        }
        return true;
    }

    public boolean isHidden(String username, String id) throws SQLException {
        if (username == null || username.isEmpty() || id == null || id.isEmpty()) {
            return false;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM group_message_hide WHERE username = ? AND message_id = ?")) {
            statement.setString(1, username);
            statement.setString(2, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void markRecall(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_message SET kind = 'recall', body = '' WHERE id = ?")) {
            statement.setString(1, id);
            statement.executeUpdate();
        }
    }

    public String groupOfLine(String id) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT group_id FROM group_message WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return "";
                }
                return rs.getString("group_id");
            }
        }
    }

    public List<GroupLine> history(String groupId, String viewer) throws SQLException {
        try (Connection connection = database.connect()) {
            var rows = HistoryQuery.query(connection, VISIBLE_HISTORY + "ORDER BY time_ms ASC, id ASC",
                    historyParams(groupId, viewer), List.of(), GroupDatabase::readLine);
            var lines = new ArrayList<GroupLine>(rows.size());
            for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, rows.size());
                lines.addAll(enrichPage(connection, rows.subList(start, end), viewer));
            }
            return lines;
        }
    }

    public Msg historyPage(String viewer, HistoryPage.Request request) throws SQLException {
        try (Connection connection = database.connect()) {
            var page = HistoryQuery.page(connection, VISIBLE_HISTORY, historyParams(request.conversation(), viewer),
                    request, GroupDatabase::readLine, StoredLine::time);
            return request.result(true, page.found(), page.older(), page.newer())
                    .putLines(enrichPage(connection, page.rows(), viewer));
        }
    }

    private static List<String> historyParams(String groupId, String viewer) {
        return List.of(groupId, viewer, viewer, viewer, viewer, viewer);
    }

    private record FileInfo(String name, long length, int pending, int waiting, String status) {}

    private static List<GroupLine> enrichPage(Connection connection, List<StoredLine> rows, String viewer)
            throws SQLException {
        List<String> texts = rows.stream().filter(row -> "text".equals(row.kind)).map(StoredLine::id).toList();
        List<String> files = rows.stream().filter(row -> "file".equals(row.kind)).map(StoredLine::id).toList();
        var unread = new HashMap<String, Integer>();
        var fileInfo = new HashMap<String, FileInfo>();
        for (ReadReceipt receipt : receiptBatch(connection, texts)) {
            unread.put(receipt.id(), receipt.unread());
        }
        if (!files.isEmpty()) {
            String sql = "SELECT f.message_id, f.filename, f.file_length, "
                    + "SUM(CASE WHEN s.status <> 'done' THEN 1 ELSE 0 END) AS pending, "
                    + "SUM(CASE WHEN s.status = 'waiting' THEN 1 ELSE 0 END) AS waiting, "
                    + "MAX(CASE WHEN s.username = ? THEN s.status ELSE '' END) AS viewer_status "
                    + "FROM group_file f LEFT JOIN group_file_state s ON s.message_id = f.message_id "
                    + "WHERE f.message_id IN (" + parameters(files.size()) + ") "
                    + "GROUP BY f.message_id, f.filename, f.file_length";
            var params = new ArrayList<String>();
            params.add(viewer);
            params.addAll(files);
            for (var entry : HistoryQuery.query(connection, sql, params, List.of(), row -> Map.entry(row.getString(1),
                    new FileInfo(row.getString(2), row.getLong(3), row.getInt(4), row.getInt(5), row.getString(6))))) {
                fileInfo.put(entry.getKey(), entry.getValue());
            }
        }
        var lines = new ArrayList<GroupLine>(rows.size());
        for (StoredLine row : rows) {
            GroupLine line;
            if ("file".equals(row.kind)) {
                FileInfo file = fileInfo.getOrDefault(row.id, new FileInfo(row.body, 0, 0, 0, ""));
                boolean sender = viewer.equals(row.from);
                line = new GroupLine(row.id, row.from, row.time, row.kind, row.body, row.target, 0, file.name,
                        file.length, sender ? "" : file.status, sender ? file.pending : 0, sender ? file.waiting : 0);
            } else {
                line = new GroupLine(row.id, row.from, row.time, row.kind, row.body, row.target,
                        unread.getOrDefault(row.id, 0));
            }
            lines.add(quoted(line, row));
        }
        return lines;
    }

    private static String parameters(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    public StoredLine lastLine(String groupId, String viewer) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, group_id, from_username, time_ms, kind, body, target_username, quote_id, quote_name, quote_text, quote_gone, piece_quotes FROM group_message "
                             + "WHERE group_id = ? AND (target_username IS NULL OR target_username = ? "
                             + "OR (kind = 'ding' AND from_username = ?)) "
                             + FILE_VISIBLE
                             + NOT_HIDDEN
                             + "ORDER BY time_ms DESC, id DESC LIMIT 1")) {
            statement.setString(1, groupId);
            statement.setString(2, viewer);
            statement.setString(3, viewer);
            statement.setString(4, viewer);
            statement.setString(5, viewer);
            statement.setString(6, viewer);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return readLine(rs);
            }
        }
    }

    public int badge(String groupId, String username) throws SQLException {
        Seat seat = seat(groupId, username);
        if (seat == null || seat.left != 0 || seat.hidden) {
            return 0;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM group_message WHERE group_id = ? AND time_ms > ? AND time_ms >= ? "
                             + "AND (target_username IS NULL OR target_username = ?) "
                             + "AND from_username <> ? "
                             + "AND kind <> 'recall' "
                             + "AND NOT EXISTS (SELECT 1 FROM group_message_hide h "
                             + "WHERE h.message_id = group_message.id AND h.username = ?) "
                             + "AND (kind <> 'file' OR EXISTS (SELECT 1 FROM group_file_state s "
                             + "WHERE s.message_id = group_message.id AND s.username = ?))")) {
            statement.setString(1, groupId);
            statement.setLong(2, seat.lastRead);
            statement.setLong(3, seat.joined);
            statement.setString(4, username);
            statement.setString(5, username);
            statement.setString(6, username);
            statement.setString(7, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return 0;
                }
                return rs.getInt(1);
            }
        }
    }

    public void touchRead(String groupId, String username, long now) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_member SET last_read_ms = ? WHERE group_id = ? AND username = ? AND left_ms IS NULL")) {
            statement.setLong(1, now);
            statement.setString(2, groupId);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public List<ReadReceipt> markTexts(String groupId, String username) throws SQLException {
        Seat seat = seat(groupId, username);
        if (seat == null || seat.left != 0) {
            return List.of();
        }
        try (Connection connection = database.connect()) {
            String sql = "SELECT id FROM group_message WHERE group_id = ? AND kind = 'text' AND from_username <> ? "
                    + "AND time_ms >= ? AND target_username IS NULL AND NOT EXISTS "
                    + "(SELECT 1 FROM group_read r WHERE r.message_id = group_message.id AND r.username = ?)";
            var ids = HistoryQuery.query(connection, sql, List.of(groupId, username), List.of(seat.joined, username),
                    row -> row.getString(1));
            if (ids.isEmpty()) {
                return List.of();
            }
            var fresh = new ArrayList<String>(ids.size());
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO group_read (message_id, username) VALUES (?, ?)")) {
                for (String id : ids) {
                    if (markOne(insert, id, username)) {
                        fresh.add(id);
                    }
                }
            }
            var receipts = new ArrayList<ReadReceipt>(fresh.size());
            for (int start = 0; start < fresh.size(); start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, fresh.size());
                receipts.addAll(receiptBatch(connection, fresh.subList(start, end)));
            }
            return receipts;
        }
    }

    public record ReadReceipt(String id, String from, int unread) {}

    private static List<ReadReceipt> receiptBatch(Connection connection, List<String> ids) throws SQLException {
        if (ids.isEmpty()) {
            return List.of();
        }
        // Keep the sender even when the final reader brings the unread count to zero.
        String sql = "SELECT m.id, m.from_username, COUNT(s.username) - COUNT(r.message_id) AS unread "
                + "FROM group_message m LEFT JOIN group_member s ON s.group_id = m.group_id "
                + "AND s.username <> m.from_username AND (s.left_ms IS NULL OR s.left_ms = 0) "
                + "AND s.hidden = 0 AND s.joined_ms <= m.time_ms "
                + "LEFT JOIN group_read r ON r.message_id = m.id AND r.username = s.username "
                + "WHERE m.id IN (" + parameters(ids.size()) + ") GROUP BY m.id, m.from_username";
        return HistoryQuery.query(connection, sql, ids, List.of(),
                row -> new ReadReceipt(row.getString(1), row.getString(2), row.getInt(3)));
    }

    public int unreadCount(String messageId) throws SQLException {
        try (Connection connection = database.connect()) {
            var receipts = receiptBatch(connection, List.of(messageId));
            return receipts.isEmpty() ? 0 : receipts.getFirst().unread();
        }
    }

    public List<String> readers(String messageId, boolean read) throws SQLException {
        StoredLine line = line(messageId);
        String groupId = groupOfLine(messageId);
        List<String> names = new ArrayList<>();
        if (line == null || groupId.isEmpty()) {
            return names;
        }
        for (Seat seat : seats(groupId)) {
            if (!eligible(seat, line)) {
                continue;
            }
            boolean seen = hasRead(messageId, seat.username);
            if (seen == read) {
                names.add(seat.username);
            }
        }
        return names;
    }

    public static boolean eligible(Seat seat, StoredLine line) {
        if (seat == null || line == null || seat.left != 0 || seat.hidden) {
            return false;
        }
        if (seat.username.equals(line.from)) {
            return false;
        }
        return seat.joined <= line.time;
    }

    public GroupLine toLine(StoredLine stored, String viewer) throws SQLException {
        int unread = "text".equals(stored.kind) ? unreadCount(stored.id) : 0;
        if (!"file".equals(stored.kind)) {
            return quoted(new GroupLine(stored.id, stored.from, stored.time, stored.kind, stored.body, stored.target, unread), stored);
        }
        String filename = stored.body;
        long length = 0L;
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT filename, file_length FROM group_file WHERE message_id = ?")) {
            statement.setString(1, stored.id);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    filename = rs.getString("filename");
                    length = rs.getLong("file_length");
                }
            }
        }
        if (viewer != null && viewer.equals(stored.from)) {
            return quoted(new GroupLine(
                    stored.id, stored.from, stored.time, stored.kind, stored.body, stored.target, unread,
                    filename, length, "", countPending(stored.id), countWaiting(stored.id)), stored);
        }
        return quoted(new GroupLine(
                stored.id, stored.from, stored.time, stored.kind, stored.body, stored.target, unread,
                filename, length, fileStatus(stored.id, viewer), 0, 0), stored);
    }

    private static GroupLine quoted(GroupLine line, StoredLine stored) {
        return new GroupLine(
                line.id(), line.from(), line.time(), line.kind(), line.body(), line.target(), line.unread(),
                line.filename(), line.length(), line.fileStatus(), line.pending(), line.waiting(),
                stored.quote(), stored.pieces());
    }

    public boolean isGroupFile(String messageId) throws SQLException {
        if (messageId == null || messageId.isEmpty()) {
            return false;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT message_id FROM group_file WHERE message_id = ?")) {
            statement.setString(1, messageId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void insertFile(String id, String groupId, String from, long time, String filename, long length,
                           List<String> recipients) throws SQLException {
        insertFile(id, groupId, from, time, filename, length, recipients, Quote.NONE);
    }

    public void insertFile(String id, String groupId, String from, long time, String filename, long length,
                           List<String> recipients, Quote quote) throws SQLException {
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO group_message (id, group_id, from_username, time_ms, kind, body, target_username, "
                                + "quote_id, quote_name, quote_text, quote_gone) "
                                + "VALUES (?, ?, ?, ?, 'file', ?, NULL, ?, ?, ?, ?)")) {
                    statement.setString(1, id);
                    statement.setString(2, groupId);
                    statement.setString(3, from);
                    statement.setLong(4, time);
                    statement.setString(5, filename);
                    bindQuote(statement, 6, quote);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO group_file (message_id, filename, file_length) VALUES (?, ?, ?)")) {
                    statement.setString(1, id);
                    statement.setString(2, filename);
                    statement.setLong(3, length);
                    statement.executeUpdate();
                }
                if (recipients != null) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO group_file_state (message_id, username, status) VALUES (?, ?, 'waiting')")) {
                        for (String username : recipients) {
                            statement.setString(1, id);
                            statement.setString(2, username);
                            statement.addBatch();
                        }
                        statement.executeBatch();
                    }
                }
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public void setFileState(String messageId, String username, String status) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_file_state SET status = ? WHERE message_id = ? AND username = ?")) {
            statement.setString(1, status);
            statement.setString(2, messageId);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public List<FileState> fileStates(String messageId) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username, status FROM group_file_state WHERE message_id = ? ORDER BY username")) {
            statement.setString(1, messageId);
            try (ResultSet rs = statement.executeQuery()) {
                List<FileState> states = new ArrayList<>();
                while (rs.next()) {
                    states.add(new FileState(rs.getString("username"), rs.getString("status")));
                }
                return states;
            }
        }
    }

    public String fileName(String messageId) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT filename FROM group_file WHERE message_id = ?")) {
            statement.setString(1, messageId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return "";
                }
                String name = rs.getString("filename");
                return name == null ? "" : name;
            }
        }
    }

    public List<String> takeWaiting(String groupId, String username) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT s.message_id FROM group_file_state s "
                             + "JOIN group_message m ON m.id = s.message_id "
                             + "WHERE m.group_id = ? AND s.username = ? AND s.status = 'waiting'")) {
            statement.setString(1, groupId);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString("message_id"));
                }
            }
        }
        if (ids.isEmpty()) {
            return ids;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_file_state SET status = 'unreceived' "
                             + "WHERE message_id IN (SELECT id FROM group_message WHERE group_id = ?) "
                             + "AND username = ? AND status = 'waiting'")) {
            statement.setString(1, groupId);
            statement.setString(2, username);
            statement.executeUpdate();
        }
        return ids;
    }

    private int countPending(String messageId) throws SQLException {
        return countFiles(messageId, "SELECT COUNT(*) FROM group_file_state WHERE message_id = ? AND status <> 'done'");
    }

    private int countWaiting(String messageId) throws SQLException {
        return countFiles(messageId, "SELECT COUNT(*) FROM group_file_state WHERE message_id = ? AND status = 'waiting'");
    }

    private int countFiles(String messageId, String sql) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, messageId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return 0;
                }
                return rs.getInt(1);
            }
        }
    }

    private String fileStatus(String messageId, String username) throws SQLException {
        if (username == null || username.isEmpty()) {
            return "";
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT status FROM group_file_state WHERE message_id = ? AND username = ?")) {
            statement.setString(1, messageId);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return "";
                }
                String status = rs.getString("status");
                return status == null ? "" : status;
            }
        }
    }

    private boolean hasRead(String messageId, String username) throws SQLException {
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username FROM group_read WHERE message_id = ? AND username = ?")) {
            statement.setString(1, messageId);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean markOne(PreparedStatement statement, String messageId, String username) throws SQLException {
        try {
            statement.setString(1, messageId);
            statement.setString(2, username);
            statement.executeUpdate();
            return true;
        } catch (SQLException ex) {
            if (isDuplicate(ex)) {
                return false;
            }
            throw ex;
        }
    }

    private static void insertGroup(Connection connection, String id, String owner, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO chat_group (id, name, owner_username, disbanded) VALUES (?, ?, ?, 0)")) {
            statement.setString(1, id);
            statement.setString(2, name);
            statement.setString(3, owner);
            statement.executeUpdate();
        }
    }

    private static void insertMember(Connection connection, String groupId, String username, String role, long now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO group_member (group_id, username, role, joined_ms, left_ms, hidden, last_read_ms) "
                        + "VALUES (?, ?, ?, ?, NULL, 0, ?)")) {
            statement.setString(1, groupId);
            statement.setString(2, username);
            statement.setString(3, role);
            statement.setLong(4, now);
            statement.setLong(5, now);
            statement.executeUpdate();
        }
    }

    private static Seat readSeat(ResultSet rs) throws SQLException {
        long left = rs.getLong("left_ms");
        if (rs.wasNull()) {
            left = 0L;
        }
        return new Seat(
                rs.getString("username"),
                rs.getString("role"),
                rs.getLong("joined_ms"),
                left,
                rs.getInt("hidden") == 1,
                rs.getLong("last_read_ms"));
    }

    private static StoredLine readLine(ResultSet rs) throws SQLException {
        String target = rs.getString("target_username");
        String quoteId = rs.getString("quote_id");
        String quoteName = rs.getString("quote_name");
        String quoteText = rs.getString("quote_text");
        boolean gone = rs.getInt("quote_gone") == 1;
        Quote quote = new Quote(quoteId, quoteName, quoteText, gone);
        String pieces = rs.getString("piece_quotes");
        return new StoredLine(
                rs.getString("id"),
                rs.getString("from_username"),
                rs.getLong("time_ms"),
                rs.getString("kind"),
                rs.getString("body"),
                target == null ? "" : target,
                quote.present() ? quote : Quote.NONE,
                pieces == null ? "" : pieces);
    }

    public void fadeQuotes(String groupId, String id) throws SQLException {
        if (groupId == null || groupId.isEmpty() || id == null || id.isEmpty()) {
            return;
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE group_message SET quote_gone = 1, quote_name = '', quote_text = '' "
                             + "WHERE group_id = ? AND quote_id = ?")) {
            statement.setString(1, groupId);
            statement.setString(2, id);
            statement.executeUpdate();
        }
        try (Connection connection = database.connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, piece_quotes FROM group_message WHERE group_id = ? AND piece_quotes LIKE ?")) {
            statement.setString(1, groupId);
            statement.setString(2, "%" + id + "%");
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String raw = rs.getString("piece_quotes");
                    String next = PieceQuotes.markGone(raw, id);
                    if (next.equals(raw == null ? "" : raw)) {
                        continue;
                    }
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE group_message SET piece_quotes = ? WHERE id = ?")) {
                        update.setString(1, next.isEmpty() ? null : next);
                        update.setString(2, rs.getString("id"));
                        update.executeUpdate();
                    }
                }
            }
        }
    }

    private static void bindQuote(PreparedStatement statement, int start, Quote quote) throws SQLException {
        Quote value = quote == null ? Quote.NONE : quote;
        if (!value.present()) {
            statement.setNull(start, Types.VARCHAR);
            statement.setNull(start + 1, Types.VARCHAR);
            statement.setNull(start + 2, Types.VARCHAR);
            statement.setInt(start + 3, 0);
            return;
        }
        statement.setString(start, value.id().isEmpty() ? null : value.id());
        statement.setString(start + 1, value.gone() ? "" : value.name());
        statement.setString(start + 2, value.gone() ? "" : value.text());
        statement.setInt(start + 3, value.gone() ? 1 : 0);
    }

    private static boolean isDuplicate(SQLException ex) {
        return Database.isDuplicate(ex) || "23000".equals(ex.getSQLState());
    }
}
