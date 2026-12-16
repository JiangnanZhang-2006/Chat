package chat.client;

import chat.launch.LocalState;
import chat.server.LocalServer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public final class OfflineService {
    private OfflineService() {
    }

    public static Endpoint connect() throws IOException, InterruptedException {
        Path data = LocalState.directory();
        Endpoint running = existing(data);
        if (running != null) {
            return running;
        }
        String java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> Path.of(entry).toAbsolutePath().toString())
                .collect(Collectors.joining(File.pathSeparator));
        Process child = new ProcessBuilder(java, "-cp", classpath, LocalServer.class.getName(),
                data.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(data.resolve("server.log").toFile()))
                .start();
        child.getOutputStream().close();
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while (System.nanoTime() < deadline) {
            running = existing(data);
            if (running != null) {
                return running;
            }
            if (!child.isAlive() && child.exitValue() != 0) {
                break;
            }
            Thread.sleep(125);
        }
        throw new IOException("本地服务启动失败，日志：" + data.resolve("server.log"));
    }

    private static Endpoint existing(Path data) {
        try {
            List<String> ready = Files.readAllLines(data.resolve(LocalState.READY_FILE));
            if (ready.size() != 2 || !ready.get(1).matches("[0-9a-f]{64}")) {
                return null;
            }
            int port = Integer.parseInt(ready.get(0));
            if (port < 1 || port > 65535) {
                return null;
            }
            Endpoint endpoint = Endpoint.offline(port, ready.get(1));
            endpoint.probe();
            return endpoint;
        } catch (IOException | NumberFormatException ex) {
            return null;
        }
    }
}
