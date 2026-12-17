package chat.server;

import org.junit.jupiter.api.Test;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManagedShutdownTest {
    @Test
    void droppingManagerPipeClosesTheListeningSocket() throws Exception {
        try (var listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             var input = new PipedInputStream();
             var output = new PipedOutputStream(input)) {
            Thread watcher = Thread.startVirtualThread(() -> ServerMain.waitForManager(input, listener));
            assertFalse(listener.isClosed());
            output.close();
            assertTrue(watcher.join(Duration.ofSeconds(2)));
            assertTrue(listener.isClosed());
        }
    }

    @Test
    void waitsForMysqlConnectionAfterWslReportsActive() throws Exception {
        var attempts = new AtomicInteger();
        ServerMain.waitForDatabase(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw new SQLException("Connection refused", "08S01");
            }
        }, Duration.ofSeconds(2), Duration.ZERO);
        assertEquals(3, attempts.get());
    }

    @Test
    void rejectsInvalidCredentialsImmediately() {
        var attempts = new AtomicInteger();
        var rejected = new SQLException("Access denied", "28000");
        assertSame(rejected, assertThrows(SQLException.class, () -> ServerMain.waitForDatabase(() -> {
            attempts.incrementAndGet();
            throw rejected;
        }, Duration.ofSeconds(2), Duration.ZERO)));
        assertEquals(1, attempts.get());
    }
}
