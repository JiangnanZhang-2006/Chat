package chat.server.db;

import chat.protocol.Avatar;
import chat.protocol.AvatarColors;
import chat.protocol.ChatRecord;
import chat.protocol.HistoryPage;
import chat.protocol.ChatTexts;
import chat.protocol.PieceQuotes;
import chat.protocol.Quote;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Properties;
import java.util.function.Predicate;

public final class Database {
    private static final String VISIBLE_HISTORY =
            "SELECT id, from_username, to_username, time_ms, kind, body, filename, file_length, file_status, read_flag, "
                    + "quote_id, quote_name, quote_text, quote_gone, piece_quotes FROM message "
                    + "WHERE ((from_username = ? AND to_username = ?) OR (from_username = ? AND to_username = ?)) "
                    + "AND NOT EXISTS (SELECT 1 FROM message_hide h WHERE h.message_id = message.id AND h.username = ?) ";
    private static final int PASSWORD_COLUMN_SIZE = 255;

    public enum RegisterStatus {
        EMPTY,
        INVALID_NAME,
        EMPTY_PASSWORD,
        TAKEN,
        CREATED
    }

    public enum PasswordStatus {
        EMPTY,
        WRONG,
        CHANGED
    }

    public record AddFriend(Status status, String other) {
        public enum Status {
            MISSING,
            SELF,
            FRIEND,
            ALREADY_SENT,
            BECAME,
            SENT
        }
    }

    public record Lookup(String status, String username, String color, Avatar avatar) {
        public Lookup {
            if (status == null || status.isEmpty()) {
                status = "missing";
            }
            if (username == null) {
                username = "";
            }
            if (color == null) {
                color = "";
            }
            if (avatar == null) {
                avatar = Avatar.NONE;
            }
        }
    }

    public record SessionSeed(String username, String color, String preview, long time, int unread) {
    }

    private final String url;
    private final String user;
    private final String password;

    private Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public static Database open(boolean migration) throws SQLException {
        Properties properties = new Properties();
        String path = System.getProperty("chat.db.config");
        if (path == null || path.isBlank()) {
            throw new SQLException("请用 -Dchat.db.config 指定服务端数据库配置");
        }
        try (InputStream in = Files.newInputStream(Path.of(path))) {
            properties.load(in);
        } catch (IOException ex) {
            throw new SQLException(ex);
        }
        String url = properties.getProperty("url");
        String user = properties.getProperty("user");
        String password = properties.getProperty("password");
        if (url == null || !url.startsWith("jdbc:mysql://") || user == null || user.isBlank()
                || password == null || password.isBlank()) {
            throw new SQLException("数据库配置须包含 MySQL URL、用户名和非空密码");
        }
        if (!migration && "root".equalsIgnoreCase(user.strip())) {
            throw new SQLException("在线服务须使用独立的 MySQL 应用账号");
        }
        return new Database(url, user, password);
    }

    public static Database offline(Path directory) {
        String file = directory.resolve("chat").toAbsolutePath().toString().replace('\\', '/').replace(";", "\\;");
        return new Database("jdbc:h2:file:" + file
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER;IGNORECASE=TRUE", "sa", "");
    }

    public static String errorLine(SQLException ex) {
        String text = ex.getMessage();
        if (text == null || text.isBlank()) {
            return ex.toString();
        }
        int newline = text.indexOf('\n');
        if (newline >= 0) {
            return text.substring(0, newline);
        }
        return text;
    }

    public void initSchema() throws SQLException {
        String text;
        try (InputStream in = Database.class.getClassLoader().getResourceAsStream("schema.sql")) {
            if (in == null) {
                throw new SQLException("schema.sql");
            }
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new SQLException(ex);
        }
        try (Connection connection = connect()) {
            if (url.startsWith("jdbc:h2:")) {
                text = text.replace(" ENGINE=InnoDB DEFAULT CHARSET=utf8mb4", "");
            }
            for (String part : text.split(";")) {
                String sql = part.trim();
                if (sql.isEmpty()) {
                    continue;
                }
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
            migrate(connection);
        }
    }

    public RegisterStatus register(String username, String password) throws SQLException {
        if (username == null || username.isBlank()) {
            return RegisterStatus.EMPTY;
        }
        if (username.length() > 64 || !username.equals(username.strip())) {
            return RegisterStatus.INVALID_NAME;
        }
        if (password == null || password.isBlank()) {
            return RegisterStatus.EMPTY_PASSWORD;
        }
        try (Connection connection = connect()) {
            if (selectUsername(connection, username) != null) {
                return RegisterStatus.TAKEN;
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO user (username, password, avatar_color) VALUES (?, ?, ?)")) {
                statement.setString(1, username);
                statement.setString(2, PasswordHash.create(password));
                statement.setString(3, AvatarColors.pick());
                statement.executeUpdate();
            } catch (SQLException ex) {
                if (isDuplicate(ex)) {
                    return RegisterStatus.TAKEN;
                }
                throw ex;
            }
            return RegisterStatus.CREATED;
        }
    }

    public String authenticate(String username, String password) throws SQLException {
        return authenticate(username, password, account -> true);
    }

    public String authenticate(String username, String password, Predicate<String> allowAccount) throws SQLException {
        String supplied = password == null ? "" : password;
        Credential credential = credential(username);
        if (credential == null || !allowAccount.test(credential.username())
                || !PasswordHash.matches(supplied, credential.hash())) {
            return null;
        }
        if (!PasswordHash.legacy(credential.hash())
                || replacePassword(credential, PasswordHash.create(supplied))) {
            return credential.username();
        }
        // A concurrent login or password change may have replaced the legacy hash.
        Credential latest = credential(credential.username());
        return latest != null && PasswordHash.matches(supplied, latest.hash()) ? latest.username() : null;
    }

    private record Credential(String username, String hash) {}

    private Credential credential(String username) throws SQLException {
        if (username == null || username.isEmpty()) {
            return null;
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username, password FROM user WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? new Credential(rs.getString("username"), rs.getString("password")) : null;
            }
        }
    }

    public PasswordStatus changePassword(String username, String oldPassword, String newPassword) throws SQLException {
        if (newPassword == null || newPassword.isBlank()) {
            return PasswordStatus.EMPTY;
        }
        String supplied = oldPassword == null ? "" : oldPassword;
        Credential credential = credential(username);
        if (credential == null || !PasswordHash.matches(supplied, credential.hash())) {
            return PasswordStatus.WRONG;
        }
        String replacement = PasswordHash.create(newPassword);
        if (replacePassword(credential, replacement)) {
            return PasswordStatus.CHANGED;
        }
        Credential latest = credential(credential.username());
        return latest != null && PasswordHash.matches(supplied, latest.hash())
                && replacePassword(latest, replacement) ? PasswordStatus.CHANGED : PasswordStatus.WRONG;
    }

    private boolean replacePassword(Credential credential, String replacement) throws SQLException {
        // The password column may use a case-insensitive collation. Compare the exact stored bytes.
        String binary = url.startsWith("jdbc:h2:") ? "VARBINARY(255)" : "BINARY";
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE user SET password = ? WHERE username = ? AND CAST(password AS " + binary
                             + ") = CAST(? AS " + binary + ")")) {
            statement.setString(1, replacement);
            statement.setString(2, credential.username());
            statement.setString(3, credential.hash());
            return statement.executeUpdate() == 1;
        }
    }

    public String findUser(String username) throws SQLException {
        try (Connection connection = connect()) {
            return selectUsername(connection, username);
        }
    }

    public List<String> friendsOf(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT friend_username FROM friend WHERE username = ? ORDER BY friend_username")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                List<String> names = new ArrayList<>();
                while (rs.next()) {
                    names.add(rs.getString("friend_username"));
                }
                return names;
            }
        }
    }

    public List<String> requestsTo(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT from_username FROM friend_request WHERE to_username = ? ORDER BY from_username")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                List<String> names = new ArrayList<>();
                while (rs.next()) {
                    names.add(rs.getString("from_username"));
                }
                return names;
            }
        }
    }

    public Lookup lookup(String me, String rawOther) throws SQLException {
        String query = rawOther == null ? "" : rawOther.trim();
        if (query.isEmpty()) {
            return new Lookup("missing", "", "", Avatar.NONE);
        }
        String other;
        String status;
        try (Connection connection = connect()) {
            other = selectUsername(connection, query);
            if (other == null) {
                return new Lookup("missing", query, "", Avatar.NONE);
            }
            if (me.equals(other)) {
                return new Lookup("self", other, "", Avatar.NONE);
            }
            if (isFriend(connection, me, other)) {
                status = "friend";
            } else if (findRequest(connection, me, other) != null) {
                status = "outgoing";
            } else if (findRequest(connection, other, me) != null) {
                status = "incoming";
            } else {
                status = "none";
            }
        }
        return new Lookup(status, other, colorOf(other), avatarOf(other));
    }

    public AddFriend addFriend(String me, String rawOther) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                String other = selectUsername(connection, rawOther);
                if (other == null) {
                    connection.rollback();
                    return new AddFriend(AddFriend.Status.MISSING, "");
                }
                if (me.equals(other)) {
                    connection.rollback();
                    return new AddFriend(AddFriend.Status.SELF, other);
                }
                if (isFriend(connection, me, other)) {
                    connection.rollback();
                    return new AddFriend(AddFriend.Status.FRIEND, other);
                }
                if (findRequest(connection, me, other) != null) {
                    connection.rollback();
                    return new AddFriend(AddFriend.Status.ALREADY_SENT, other);
                }
                if (findRequest(connection, other, me) != null) {
                    deleteRequest(connection, other, me);
                    insertFriends(connection, me, other);
                    connection.commit();
                    return new AddFriend(AddFriend.Status.BECAME, other);
                }
                insertRequest(connection, me, other);
                connection.commit();
                return new AddFriend(AddFriend.Status.SENT, other);
            } catch (SQLException ex) {
                connection.rollback();
                if (isDuplicate(ex)) {
                    return new AddFriend(AddFriend.Status.ALREADY_SENT, "");
                }
                throw ex;
            }
        }
    }

    public String accept(String me, String rawRequester) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                String requester = findRequest(connection, rawRequester, me);
                if (requester == null) {
                    connection.rollback();
                    return null;
                }
                if (deleteRequest(connection, requester, me) == 0) {
                    connection.rollback();
                    return null;
                }
                insertFriends(connection, me, requester);
                connection.commit();
                return requester;
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public boolean unfriend(String me, String rawOther) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                String other = selectUsername(connection, rawOther);
                if (other == null || me.equals(other) || !isFriend(connection, me, other)) {
                    connection.rollback();
                    return false;
                }
                deleteFriend(connection, me, other);
                deleteFriend(connection, other, me);
                connection.commit();
                return true;
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public String reject(String me, String rawRequester) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                String requester = findRequest(connection, rawRequester, me);
                if (requester == null) {
                    connection.rollback();
                    return null;
                }
                if (deleteRequest(connection, requester, me) == 0) {
                    connection.rollback();
                    return null;
                }
                connection.commit();
                return requester;
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public String colorOf(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT avatar_color FROM user WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return AvatarColors.normalize(null);
                }
                return AvatarColors.normalize(rs.getString("avatar_color"));
            }
        }
    }

    public Avatar avatarOf(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT avatar_mime, avatar_bytes FROM user WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Avatar.NONE;
                }
                return readAvatar(rs);
            }
        }
    }

    public void setAvatar(String username, String mime, byte[] bytes) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE user SET avatar_mime = ?, avatar_bytes = ? WHERE username = ?")) {
            statement.setString(1, mime);
            statement.setBytes(2, bytes);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public void clearAvatar(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE user SET avatar_mime = NULL, avatar_bytes = NULL WHERE username = ?")) {
            statement.setString(1, username);
            statement.executeUpdate();
        }
    }

    public boolean isFriend(String username, String friend) throws SQLException {
        try (Connection connection = connect()) {
            return isFriend(connection, username, friend);
        }
    }

    public Set<String> peers(String username) throws SQLException {
        Set<String> names = new LinkedHashSet<>();
        names.addAll(friendsOf(username));
        names.addAll(requestsTo(username));
        names.addAll(requestsFrom(username));
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT from_username, to_username FROM message WHERE from_username = ? OR to_username = ?")) {
            statement.setString(1, username);
            statement.setString(2, username);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String from = rs.getString("from_username");
                    String to = rs.getString("to_username");
                    if (!username.equals(from)) {
                        names.add(from);
                    }
                    if (!username.equals(to)) {
                        names.add(to);
                    }
                }
            }
        }
        names.remove(username);
        return names;
    }

    public List<String> requestsFrom(String username) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT to_username FROM friend_request WHERE from_username = ? ORDER BY to_username")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                List<String> names = new ArrayList<>();
                while (rs.next()) {
                    names.add(rs.getString("to_username"));
                }
                return names;
            }
        }
    }

    public List<SessionSeed> sessionSeeds(String username) throws SQLException {
        List<SessionSeed> seeds = new ArrayList<>();
        for (String peer : peers(username)) {
            ChatRecord last = lastMessage(username, peer);
            String preview = "";
            long time = 0L;
            if (last != null) {
                if ("recall".equals(last.kind())) {
                    preview = ChatTexts.notice(last.from(), username.equals(last.from()));
                } else {
                    preview = ChatTexts.preview(last.kind(), last.body(), last.filename(), username.equals(last.from()));
                }
                time = last.time();
            } else {
                time = latestTime(username, peer);
            }
            seeds.add(new SessionSeed(peer, colorOf(peer), preview, time, unreadCount(username, peer)));
        }
        return seeds;
    }

    public ChatRecord insert(ChatRecord record) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO message (id, from_username, to_username, time_ms, kind, body, filename, file_length, file_status, read_flag, quote_id, quote_name, quote_text, quote_gone, piece_quotes) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, record.id());
            statement.setString(2, record.from());
            statement.setString(3, record.to());
            statement.setLong(4, record.time());
            statement.setString(5, record.kind());
            statement.setString(6, record.body());
            statement.setString(7, emptyToNull(record.filename()));
            if (record.length() == 0 && !"file".equals(record.kind())) {
                statement.setNull(8, java.sql.Types.BIGINT);
            } else {
                statement.setLong(8, record.length());
            }
            statement.setString(9, emptyToNull(record.fileStatus()));
            statement.setInt(10, record.read() ? 1 : 0);
            bindQuote(statement, 11, record.quote(), record.pieceQuotes());
            statement.executeUpdate();
            return record;
        } catch (SQLException ex) {
            if (!isDuplicate(ex)) {
                throw ex;
            }
            ChatRecord existing = findMessage(record.id());
            if (existing == null) {
                return record;
            }
            return existing;
        }
    }

    public List<ChatRecord> history(String username, String peer) throws SQLException {
        try (Connection connection = connect()) {
            return HistoryQuery.query(connection, VISIBLE_HISTORY + "ORDER BY time_ms ASC, id ASC",
                    List.of(username, peer, peer, username, username), List.of(), Database::readRecord);
        }
    }

    public chat.protocol.Msg historyPage(String username, String peer, HistoryPage.Request request) throws SQLException {
        try (Connection connection = connect()) {
            var page = HistoryQuery.page(connection, VISIBLE_HISTORY, List.of(username, peer, peer, username, username),
                    request, Database::readRecord, ChatRecord::time);
            return request.result(true, page.found(), page.older(), page.newer()).putMessages(page.rows());
        }
    }

    public List<String> markRead(String reader, String peer) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM message WHERE from_username = ? AND to_username = ? AND read_flag = 0")) {
                    statement.setString(1, peer);
                    statement.setString(2, reader);
                    try (ResultSet rs = statement.executeQuery()) {
                        while (rs.next()) {
                            ids.add(rs.getString("id"));
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "UPDATE message SET read_flag = 1 WHERE from_username = ? AND to_username = ? AND read_flag = 0")) {
                        statement.setString(1, peer);
                        statement.setString(2, reader);
                        statement.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
        return ids;
    }

    public void updateFileStatus(String id, String status) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE message SET file_status = ? WHERE id = ?")) {
            statement.setString(1, status);
            statement.setString(2, id);
            statement.executeUpdate();
        }
    }

    // Offers and transfer sockets live only in the server process. Run once after
    // acquiring the local server lock or binding the online listener, before accepting clients.
    public void recoverInterruptedTransfers() throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.executeUpdate("UPDATE message SET file_status = CASE file_status "
                        + "WHEN 'waiting' THEN 'sender_left' ELSE 'failed' END "
                        + "WHERE kind = 'file' AND file_status IN ('waiting', 'transferring')");
                statement.executeUpdate("UPDATE group_file_state SET status = CASE status "
                        + "WHEN 'waiting' THEN 'sender_left' ELSE 'failed' END "
                        + "WHERE status IN ('waiting', 'transferring')");
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    public void requireCurrentSchema() throws SQLException {
        try (Connection connection = connect()) {
            if (passwordColumnSize(connection) < PASSWORD_COLUMN_SIZE) {
                throw new SQLException("请先以迁移账号运行 ServerMain --init-db");
            }
        }
    }

    private static int passwordColumnSize(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT password FROM user WHERE 1 = 0")) {
            return result.getMetaData().getPrecision(1);
        }
    }

    private void migrate(Connection connection) throws SQLException {
        if (passwordColumnSize(connection) < PASSWORD_COLUMN_SIZE) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE user MODIFY COLUMN password VARCHAR(255) NOT NULL");
            }
        }
        addColumn(connection, "ALTER TABLE user ADD COLUMN avatar_color CHAR(7) NULL");
        addColumn(connection, "ALTER TABLE user ADD COLUMN avatar_mime VARCHAR(64) NULL");
        addColumn(connection, "ALTER TABLE user ADD COLUMN avatar_bytes MEDIUMBLOB NULL");
        addColumn(connection, "ALTER TABLE message ADD COLUMN quote_id VARCHAR(64) NULL");
        addColumn(connection, "ALTER TABLE message ADD COLUMN quote_name VARCHAR(64) NULL");
        addColumn(connection, "ALTER TABLE message ADD COLUMN quote_text TEXT NULL");
        addColumn(connection, "ALTER TABLE message ADD COLUMN quote_gone TINYINT NOT NULL DEFAULT 0");
        addColumn(connection, "ALTER TABLE message ADD COLUMN piece_quotes TEXT NULL");
        addColumn(connection, "ALTER TABLE group_message ADD COLUMN quote_id VARCHAR(64) NULL");
        addColumn(connection, "ALTER TABLE group_message ADD COLUMN quote_name VARCHAR(64) NULL");
        addColumn(connection, "ALTER TABLE group_message ADD COLUMN quote_text TEXT NULL");
        addColumn(connection, "ALTER TABLE group_message ADD COLUMN quote_gone TINYINT NOT NULL DEFAULT 0");
        addColumn(connection, "ALTER TABLE group_message ADD COLUMN piece_quotes TEXT NULL");
        List<String> blank = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT username FROM user WHERE avatar_color IS NULL OR avatar_color = ''")) {
            while (rs.next()) {
                blank.add(rs.getString("username"));
            }
        }
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE user SET avatar_color = ? WHERE username = ?")) {
            for (String name : blank) {
                update.setString(1, AvatarColors.pick());
                update.setString(2, name);
                update.executeUpdate();
            }
        }
    }

    private ChatRecord lastMessage(String username, String peer) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, from_username, to_username, time_ms, kind, body, filename, file_length, file_status, read_flag, quote_id, quote_name, quote_text, quote_gone, piece_quotes "
                             + "FROM message WHERE ((from_username = ? AND to_username = ?) OR (from_username = ? AND to_username = ?)) "
                             + "AND NOT EXISTS (SELECT 1 FROM message_hide h WHERE h.message_id = message.id AND h.username = ?) "
                             + "ORDER BY time_ms DESC, id DESC LIMIT 1")) {
            statement.setString(1, username);
            statement.setString(2, peer);
            statement.setString(3, peer);
            statement.setString(4, username);
            statement.setString(5, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return readRecord(rs);
            }
        }
    }

    private long latestTime(String username, String peer) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT MAX(time_ms) FROM message WHERE (from_username = ? AND to_username = ?) "
                             + "OR (from_username = ? AND to_username = ?)")) {
            statement.setString(1, username);
            statement.setString(2, peer);
            statement.setString(3, peer);
            statement.setString(4, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return 0L;
                }
                return rs.getLong(1);
            }
        }
    }

    private int unreadCount(String username, String peer) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM message WHERE from_username = ? AND to_username = ? AND read_flag = 0 "
                             + "AND kind <> 'recall' "
                             + "AND NOT EXISTS (SELECT 1 FROM message_hide h WHERE h.message_id = message.id AND h.username = ?)")) {
            statement.setString(1, peer);
            statement.setString(2, username);
            statement.setString(3, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return 0;
                }
                return rs.getInt(1);
            }
        }
    }

    public ChatRecord findMessage(String id) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, from_username, to_username, time_ms, kind, body, filename, file_length, file_status, read_flag, quote_id, quote_name, quote_text, quote_gone, piece_quotes "
                             + "FROM message WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return readRecord(rs);
            }
        }
    }

    public boolean isHidden(String username, String id) throws SQLException {
        if (username == null || username.isEmpty() || id == null || id.isEmpty()) {
            return false;
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM message_hide WHERE username = ? AND message_id = ?")) {
            statement.setString(1, username);
            statement.setString(2, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean hideMessage(String username, String id) throws SQLException {
        ChatRecord record = findMessage(id);
        if (record == null || username == null || username.isEmpty()) {
            return false;
        }
        if (!username.equals(record.from()) && !username.equals(record.to())) {
            return false;
        }
        if (!"text".equals(record.kind()) && !"file".equals(record.kind())) {
            return false;
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT IGNORE INTO message_hide (username, message_id) VALUES (?, ?)")) {
            statement.setString(1, username);
            statement.setString(2, id);
            statement.executeUpdate();
        }
        return true;
    }

    public String recallMessage(String username, String id, long now) throws SQLException {
        ChatRecord record = findMessage(id);
        if (record == null) {
            return null;
        }
        if (username == null || !username.equals(record.from())) {
            return "不能撤回";
        }
        if ("recall".equals(record.kind())) {
            return "";
        }
        if (!"text".equals(record.kind()) && !"file".equals(record.kind())) {
            return "不能撤回";
        }
        if (record.time() <= 0 || now - record.time() > ChatTexts.RECALL_MS) {
            return "已超过两分钟";
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE message SET kind = 'recall', body = '', filename = NULL, file_length = NULL, file_status = NULL "
                             + "WHERE id = ?")) {
            statement.setString(1, id);
            statement.executeUpdate();
        }
        return "";
    }

    public void fadeQuotes(String id, String left, String right) throws SQLException {
        if (id == null || id.isEmpty()) {
            return;
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE message SET quote_gone = 1, quote_name = '', quote_text = '' "
                             + "WHERE quote_id = ? AND ((from_username = ? AND to_username = ?) "
                             + "OR (from_username = ? AND to_username = ?))")) {
            statement.setString(1, id);
            statement.setString(2, left);
            statement.setString(3, right);
            statement.setString(4, right);
            statement.setString(5, left);
            statement.executeUpdate();
        }
        fadePieceQuotes(id, left, right);
    }

    private void fadePieceQuotes(String id, String left, String right) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, piece_quotes FROM message WHERE piece_quotes LIKE ? "
                             + "AND ((from_username = ? AND to_username = ?) OR (from_username = ? AND to_username = ?))")) {
            statement.setString(1, "%" + id + "%");
            statement.setString(2, left);
            statement.setString(3, right);
            statement.setString(4, right);
            statement.setString(5, left);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String raw = rs.getString("piece_quotes");
                    String next = PieceQuotes.markGone(raw, id);
                    if (next.equals(raw == null ? "" : raw)) {
                        continue;
                    }
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE message SET piece_quotes = ? WHERE id = ?")) {
                        update.setString(1, next.isEmpty() ? null : next);
                        update.setString(2, rs.getString("id"));
                        update.executeUpdate();
                    }
                }
            }
        }
    }

    private static void bindQuote(PreparedStatement statement, int start, Quote quote, String pieces) throws SQLException {
        Quote value = quote == null ? Quote.NONE : quote;
        if (!value.present()) {
            statement.setNull(start, java.sql.Types.VARCHAR);
            statement.setNull(start + 1, java.sql.Types.VARCHAR);
            statement.setNull(start + 2, java.sql.Types.VARCHAR);
            statement.setInt(start + 3, 0);
        } else {
            statement.setString(start, emptyToNull(value.id()));
            statement.setString(start + 1, value.gone() ? "" : value.name());
            statement.setString(start + 2, value.gone() ? "" : value.text());
            statement.setInt(start + 3, value.gone() ? 1 : 0);
        }
        statement.setString(start + 4, emptyToNull(pieces));
    }

    private static Quote readQuote(ResultSet rs) throws SQLException {
        String id = rs.getString("quote_id");
        String name = rs.getString("quote_name");
        String text = rs.getString("quote_text");
        boolean gone = rs.getInt("quote_gone") == 1;
        Quote quote = new Quote(id, name, text, gone);
        return quote.present() ? quote : Quote.NONE;
    }

    private static void addColumn(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException ex) {
            if (ex.getErrorCode() != 1060 && !"42S21".equals(ex.getSQLState()) && ex.getErrorCode() != 42121) {
                throw ex;
            }
        }
    }

    private static Avatar readAvatar(ResultSet rs) throws SQLException {
        String mime = rs.getString("avatar_mime");
        byte[] bytes = rs.getBytes("avatar_bytes");
        if (mime == null || mime.isEmpty() || bytes == null || bytes.length == 0) {
            return Avatar.NONE;
        }
        return new Avatar(mime, Base64.getEncoder().encodeToString(bytes));
    }

    private static ChatRecord readRecord(ResultSet rs) throws SQLException {
        String filename = rs.getString("filename");
        if (filename == null) {
            filename = "";
        }
        String status = rs.getString("file_status");
        if (status == null) {
            status = "";
        }
        long length = rs.getLong("file_length");
        if (rs.wasNull()) {
            length = 0L;
        }
        return new ChatRecord(
                rs.getString("id"),
                rs.getString("from_username"),
                rs.getString("to_username"),
                rs.getLong("time_ms"),
                rs.getString("kind"),
                rs.getString("body"),
                filename,
                length,
                status,
                rs.getInt("read_flag") != 0,
                readQuote(rs),
                rs.getString("piece_quotes"));
    }

    private static String emptyToNull(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return value;
    }

    Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private static String selectUsername(Connection connection, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT username FROM user WHERE username = ?")) {
            statement.setString(1, username);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rs.getString("username");
            }
        }
    }

    private static boolean isFriend(Connection connection, String username, String friend) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT username FROM friend WHERE username = ? AND friend_username = ?")) {
            statement.setString(1, username);
            statement.setString(2, friend);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String findRequest(Connection connection, String from, String to) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT from_username FROM friend_request WHERE from_username = ? AND to_username = ?")) {
            statement.setString(1, from);
            statement.setString(2, to);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rs.getString("from_username");
            }
        }
    }

    private static int deleteRequest(Connection connection, String from, String to) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM friend_request WHERE from_username = ? AND to_username = ?")) {
            statement.setString(1, from);
            statement.setString(2, to);
            return statement.executeUpdate();
        }
    }

    private static void insertRequest(Connection connection, String from, String to) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO friend_request (from_username, to_username) VALUES (?, ?)")) {
            statement.setString(1, from);
            statement.setString(2, to);
            statement.executeUpdate();
        }
    }

    private static void insertFriends(Connection connection, String a, String b) throws SQLException {
        insertFriend(connection, a, b);
        insertFriend(connection, b, a);
    }

    private static void deleteFriend(Connection connection, String username, String friend) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM friend WHERE username = ? AND friend_username = ?")) {
            statement.setString(1, username);
            statement.setString(2, friend);
            statement.executeUpdate();
        }
    }

    private static void insertFriend(Connection connection, String username, String friend) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO friend (username, friend_username) VALUES (?, ?)")) {
            statement.setString(1, username);
            statement.setString(2, friend);
            statement.executeUpdate();
        } catch (SQLException ex) {
            if (!isDuplicate(ex)) {
                throw ex;
            }
        }
    }

    static boolean isDuplicate(SQLException ex) {
        return ex.getErrorCode() == 1062 || "23505".equals(ex.getSQLState());
    }

}
