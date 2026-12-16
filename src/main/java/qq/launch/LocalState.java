package qq.launch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;

public final class LocalState {
    public static final String LOOPBACK = "127.0.0.1";
    public static final String READY_FILE = "server.ready";

    private LocalState() {
    }

    public static Path directory() throws IOException {
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String appData = System.getenv("LOCALAPPDATA");
        Path base;
        if (os.startsWith("windows")) {
            base = appData == null ? Path.of(home, "AppData", "Local") : Path.of(appData);
        } else if (os.startsWith("mac")) {
            base = Path.of(home, "Library", "Application Support");
        } else {
            base = Path.of(home, ".local", "share");
        }
        String override = System.getProperty("qq.offline.directory");
        Path directory = override == null ? base.resolve("CourseChat") : Path.of(override);
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        }
        return Files.createDirectories(directory);
    }
}
