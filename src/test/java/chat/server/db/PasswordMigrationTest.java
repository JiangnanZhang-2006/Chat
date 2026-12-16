package chat.server.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class PasswordMigrationTest {
    @TempDir
    Path directory;

    @Test
    void oldDatabaseUpgradesPasswordsOnlyAfterVerification() throws Exception {
        Database database = Database.offline(directory);
        database.initSchema();
        String legacy = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-1").digest("旧密码".getBytes(StandardCharsets.UTF_8)));
        try (var connection = DriverManager.getConnection(url(), "sa", "");
             var statement = connection.createStatement();
             var insert = connection.prepareStatement("INSERT INTO user (username, password) VALUES (?, ?)")) {
            statement.execute("ALTER TABLE user MODIFY COLUMN password CHAR(40) NOT NULL");
            insert.setString(1, "Original");
            insert.setString(2, legacy);
            insert.executeUpdate();
        }

        database.initSchema();
        database.initSchema();
        assertNull(database.authenticate("original", "错误密码"));
        assertEquals(legacy, storedHash("Original"));
        assertEquals("Original", database.authenticate("original", "旧密码"));
        assertTrue(storedHash("Original").startsWith("$argon2id$"));
        assertEquals("Original", database.authenticate("Original", "旧密码"));
        assertEquals(Database.PasswordStatus.CHANGED, database.changePassword("Original", "旧密码", "新密码"));
        assertNull(database.authenticate("Original", "旧密码"));
        assertEquals("Original", database.authenticate("Original", "新密码"));

        assertEquals(Database.RegisterStatus.CREATED, database.register("Another", "新密码"));
        assertTrue(storedHash("Another").startsWith("$argon2id$"));
        assertNotEquals(storedHash("Original"), storedHash("Another"));
    }

    private String storedHash(String username) throws Exception {
        try (var connection = DriverManager.getConnection(url(), "sa", "");
             var select = connection.prepareStatement("SELECT password FROM user WHERE username = ?")) {
            select.setString(1, username);
            try (var result = select.executeQuery()) {
                assertTrue(result.next());
                return result.getString(1);
            }
        }
    }

    private String url() {
        return "jdbc:h2:file:" + directory.resolve("chat").toAbsolutePath().toString().replace('\\', '/')
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER;IGNORECASE=TRUE";
    }
}
