package chat.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static chat.admin.ServiceStack.Service.*;
import static org.junit.jupiter.api.Assertions.*;

class ManagerLogTest {
    @TempDir Path data;

    @Test
    void separatesSearchesRedactsAndExpiresLogs() throws Exception {
        var log = new ManagerLog(data);
        LocalDate today = LocalDate.now();
        log.record(CHAT, "ready");
        log.record(TUNNEL, today, "Connected using test-private-value", "test-private-value");
        log.record(TUNNEL, today, "token = also-private", "");
        Path expired = data.resolve("tunnel").resolve(today.minusDays(7) + ".1.log");
        Files.writeString(expired, "expired");
        log.expire();
        assertFalse(Files.exists(expired));
        assertTrue(log.read(CHAT, "READY").contains("ready"));
        assertFalse(log.read(CHAT, "").contains("Connected"));
        assertTrue(log.read(TUNNEL, "connected").contains("[已隐藏]"));
        assertFalse(log.read(TUNNEL, "").contains("private"));
    }

    @Test
    void decodesWslListAndLinuxCommandOutput() {
        assertEquals("Ubuntu\r\n", WindowsServices.decodeOutput("Ubuntu\r\n".getBytes(StandardCharsets.UTF_16LE)));
        assertEquals("active\n", WindowsServices.decodeOutput("active\n".getBytes(StandardCharsets.UTF_8)));
    }
}
