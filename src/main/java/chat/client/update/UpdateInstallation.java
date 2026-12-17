package chat.client.update;

import chat.launch.LocalState;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

final class UpdateInstallation implements AutoCloseable {
    private final Path launcher;
    private final Path destination;
    private final Path state;
    private final boolean windows;
    private final Path clientFile;
    private final FileChannel clientChannel;
    private final FileLock clientLock;

    static UpdateInstallation enter(String appPath, boolean windows) throws IOException {
        Path launcher = Path.of(appPath).toRealPath();
        Path destination = windows ? launcher : launcher.getParent().getParent().getParent();
        Path state = Files.createDirectories(LocalState.directory().resolve("updates")).toRealPath();
        try (var gate = open(state.resolve("clients.lock")); var ignored = gate.lock()) {
            Path marker = state.resolve("installing");
            if (Files.exists(marker)) {
                if (helperRunning(marker)) {
                    return null;
                }
                Files.deleteIfExists(marker);
            }
            return new UpdateInstallation(launcher, destination, state, windows);
        }
    }

    private static String readStatus(Path file) throws IOException {
        // Corrupted bytes become invalid status text and can be discarded on startup.
        return new String(Files.readAllBytes(file), StandardCharsets.US_ASCII).strip();
    }

    private static boolean helperRunning(Path marker) throws IOException {
        try {
            long pid = Long.parseLong(readStatus(marker));
            if (pid <= 0) {
                return false;
            }
            var helper = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
            if (helper.isEmpty()) {
                return false;
            }
            // A PID can be reused after a crash. Allow for coarse filesystem timestamps.
            var latestStart = Files.getLastModifiedTime(marker).toInstant().plusSeconds(2);
            return helper.get().info().startInstant().map(start -> !start.isAfter(latestStart)).orElse(true);
        } catch (NumberFormatException | NoSuchFileException ex) {
            // The marker was only partly written, or the helper just removed it.
            return false;
        }
    }

    private UpdateInstallation(Path launcher, Path destination, Path state, boolean windows) throws IOException {
        this.launcher = launcher;
        this.destination = destination;
        this.state = state;
        this.windows = windows;
        clientFile = state.resolve("client-" + ProcessHandle.current().pid() + ".lock");
        clientChannel = open(clientFile);
        try {
            clientLock = clientChannel.lock();
        } catch (IOException | RuntimeException ex) {
            clientChannel.close();
            throw ex;
        }
    }

    Path staging() throws IOException {
        return Files.createTempDirectory(state, "download-");
    }

    boolean previousUpdateFailed(String installedVersion) throws IOException {
        try (var gate = open(state.resolve("clients.lock")); var ignored = gate.lock()) {
            Path result = state.resolve("result.txt");
            if (!Files.exists(result)) {
                return false;
            }
            String text = readStatus(result);
            Files.delete(result);
            String failurePrefix = "failed ";
            return text.startsWith(failurePrefix)
                    && UpdateRelease.isNewerVersion(text.substring(failurePrefix.length()), installedVersion);
        }
    }

    boolean start(UpdateRelease release, Path file) throws IOException {
        try (var gate = open(state.resolve("clients.lock")); var ignored = gate.lock()) {
            if (anotherClient()) {
                return false;
            }
            launchHelper(release, file);
            return true;
        }
    }

    private boolean anotherClient() throws IOException {
        try (var clients = Files.newDirectoryStream(state, "client-*.lock")) {
            for (Path file : clients) {
                if (!clientFile.equals(file)) {
                    try (var channel = open(file); var lock = channel.tryLock()) {
                        if (lock == null) {
                            return true;
                        }
                    }
                    Files.deleteIfExists(file);
                }
            }
        }
        return false;
    }

    private void launchHelper(UpdateRelease release, Path file) throws IOException {
        Path directory = file.getParent();
        Path marker = state.resolve("installing");
        Path script = directory.resolve(windows ? "install.ps1" : "install.sh");
        byte[] scriptBytes;
        try (var source = UpdateInstallation.class.getResourceAsStream("/updates/" + script.getFileName())) {
            if (source == null) {
                throw new IOException("缺少安装程序");
            }
            scriptBytes = source.readAllBytes();
        }
        Path ready = directory.resolve("helper.ready");
        Files.deleteIfExists(ready);
        if (!windows) {
            Files.write(script, scriptBytes);
        }
        List<String> command = windows
                ? List.of(Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0",
                        "powershell.exe").toString(), "-NoProfile", "-NonInteractive", "-EncodedCommand",
                        Base64.getEncoder().encodeToString(new String(scriptBytes, StandardCharsets.UTF_8)
                                .getBytes(StandardCharsets.UTF_16LE)))
                : List.of("/bin/bash", script.toString());
        ProcessBuilder helper = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true).redirectOutput(state.resolve("install.log").toFile());
        var environment = helper.environment();
        environment.put("CHAT_OTA_PARENT", Long.toString(ProcessHandle.current().pid()));
        environment.put("CHAT_OTA_FILE", file.toString());
        environment.put("CHAT_OTA_SHA256", release.sha256());
        environment.put("CHAT_OTA_VERSION", release.version());
        environment.put("CHAT_OTA_DESTINATION", destination.toString());
        environment.put("CHAT_OTA_LAUNCHER", launcher.toString());
        environment.put("CHAT_OTA_STATE", state.toString());
        environment.put("CHAT_OTA_SERVER", Files.exists(state.getParent().resolve(LocalState.READY_FILE))
                && offlineServerRunning() ? state.getParent().toString() : "");
        Process process = helper.start();
        process.getOutputStream().close();
        try {
            Files.writeString(marker, Long.toString(process.pid()));
            for (int attempt = 0; attempt < 50 && process.isAlive(); attempt++) {
                if (Files.exists(ready)) {
                    return;
                }
                Thread.sleep(100);
            }
            throw new IOException("安装程序未就绪：" + state.resolve("install.log"));
        } catch (IOException | InterruptedException ex) {
            process.destroy();
            Files.deleteIfExists(marker);
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IOException(ex);
        }
    }

    private boolean offlineServerRunning() throws IOException {
        try (var channel = open(state.getParent().resolve("server.lock")); var lock = channel.tryLock()) {
            return lock == null;
        }
    }

    private static FileChannel open(Path path) throws IOException {
        return FileChannel.open(path, CREATE, WRITE);
    }

    @Override
    public void close() throws IOException {
        try (var gate = open(state.resolve("clients.lock")); var ignored = gate.lock()) {
            try (clientChannel; clientLock) {
                // Keep the lease for the whole lifetime of this packaged client.
            }
            Files.deleteIfExists(clientFile);
        }
    }
}
