package chat.client.update;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class UpdateInstallationTest {
    @TempDir
    Path localState;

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
        String property = "chat.offline.directory";
        String previous = System.setProperty(property, localState.toString());
        try {
            Path launcher = Files.createFile(localState.resolve("Chat.exe"));
            Path updates = Files.createDirectory(localState.resolve("updates"));
            Files.writeString(updates.resolve("result.txt"), result + "\n");
            try (var installation = UpdateInstallation.enter(launcher.toString(), true)) {
                assertEquals(expected, installation.previousUpdateFailed(installed));
                assertFalse(Files.exists(updates.resolve("result.txt")));
                assertFalse(installation.previousUpdateFailed(installed));
            }
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }
}
