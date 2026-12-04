package qq.server.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public final class Database {
    public enum RegisterStatus {
        EMPTY,
        TAKEN,
        CREATED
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

    private final String url;
    private final String user;
    private final String password;

    private Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public static Database open() throws SQLException {
        Properties properties = new Properties();
        try (InputStream in = Database.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in == null) {
                throw new SQLException("db.properties");
            }
            properties.load(in);
        } catch (IOException ex) {
            throw new SQLException(ex);
        }
        String url = properties.getProperty("url");
        String user = properties.getProperty("user");
        String password = properties.getProperty("password");
        if (url == null || user == null || password == null) {
            throw new SQLException("db.properties");
        }
        return new Database(url, user, password);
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
            for (String part : text.split(";")) {
                String sql = part.trim();
                if (sql.isEmpty()) {
                    continue;
                }
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
        }
    }

    public RegisterStatus register(String username, String password) throws SQLException {
        if (username == null || username.isEmpty()) {
            return RegisterStatus.EMPTY;
        }
        if (password == null) {
            password = "";
        }
        try (Connection connection = connect()) {
            if (selectUsername(connection, username) != null) {
                return RegisterStatus.TAKEN;
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO user (username, password) VALUES (?, ?)")) {
                statement.setString(1, username);
                statement.setString(2, sha1(password));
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
        if (username == null) {
            username = "";
        }
        if (password == null) {
            password = "";
        }
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username FROM user WHERE username = ? AND password = ?")) {
            statement.setString(1, username);
            statement.setString(2, sha1(password));
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rs.getString("username");
            }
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

    private Connection connect() throws SQLException {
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

    private static boolean isDuplicate(SQLException ex) {
        return ex.getErrorCode() == 1062;
    }

    // 当前这台 MySQL 没有 SHA1()，结果仍是它原来的 40 位小写十六进制。
    private static String sha1(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
