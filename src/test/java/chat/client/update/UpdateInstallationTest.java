package chat.client.update;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class UpdateInstallationTest {
    private static final String DIRECTORY = "chat.offline.directory";
    @TempDir
    Path localState;
    private Path launcher;
    private Path updates;
    private String previous;

    @BeforeEach
    void prepareInstallation() throws Exception {
        previous = System.setProperty(DIRECTORY, localState.toString());
        launcher = Files.createFile(localState.resolve("Chat.exe"));
        updates = Files.createDirectory(localState.resolve("updates"));
    }

    @AfterEach
    void restoreDirectory() {
        if (previous == null) {
            System.clearProperty(DIRECTORY);
        } else {
            System.setProperty(DIRECTORY, previous);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "broken", "0", "-1", "99999999999999999999"})
    void recoversFromInvalidInstallMarker(String contents) throws Exception {
        Path marker = Files.writeString(updates.resolve("installing"), contents);
        try (var installation = UpdateInstallation.enter(launcher.toString(), true)) {
            assertNotNull(installation);
            assertFalse(Files.exists(marker));
        }
    }

    @Test
    void consumesCorruptResultWithoutBlockingFurtherUpdateChecks() throws Exception {
        Path result = Files.write(updates.resolve("result.txt"), new byte[] {(byte) 0xff});
        try (var installation = UpdateInstallation.enter(launcher.toString(), true)) {
            assertFalse(installation.previousUpdateFailed("1.0.9"));
            assertFalse(Files.exists(result));
        }
    }

    @Test
    void ignoresReusedProcessIdButBlocksWhileHelperIsAlive() throws Exception {
        String pid = Long.toString(ProcessHandle.current().pid());
        Path marker = Files.writeString(updates.resolve("installing"), pid);
        assertNull(UpdateInstallation.enter(launcher.toString(), true));
        assertEquals(pid, Files.readString(marker));

        Files.setLastModifiedTime(marker, FileTime.fromMillis(0));
        try (var installation = UpdateInstallation.enter(launcher.toString(), true)) {
            assertNotNull(installation);
            assertFalse(Files.exists(marker));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "failed, 1.0.9, false",
            "failed 1.0.9, 1.0.9, false",
            "failed 1.0.9, 1.0.10, false",
            "failed 1.0.10, 1.0.9, true",
            "failed invalid, 1.0.9, false",
            "restart, 1.0.9, false"
    })
    void consumesFailureResultsAndOnlyReportsNewerTargets(String result, String installed, boolean expected)
            throws Exception {
        Files.writeString(updates.resolve("result.txt"), result + "\n");
        try (var installation = UpdateInstallation.enter(launcher.toString(), true)) {
            assertEquals(expected, installation.previousUpdateFailed(installed));
            assertFalse(Files.exists(updates.resolve("result.txt")));
            assertFalse(installation.previousUpdateFailed(installed));
        }
    }
}
