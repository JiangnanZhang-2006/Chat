import chat.protocol.Msg;
import chat.protocol.Wire;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

public final class UpdateSmoke {
    private static final String INITIAL = "1.0.4";
    private static final String TARGET = "1.0.5";

    public static void main(String[] args) throws Exception {
        Path launcher = Path.of(args[0]).toRealPath();
        Path test = Path.of(args[1]).toAbsolutePath();
        Path artifacts = Path.of(args[2]).toAbsolutePath();
        Path agent = Path.of(args[3]).toAbsolutePath();
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path fixture = Files.createDirectories(test.resolve("offline"));
        Path store = test.resolve("localhost.p12");
        createCertificate(store);
        char[] password = "trial-only".toCharArray();
        KeyStore keys = KeyStore.getInstance(store.toFile(), password);
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(managers.getKeyManagers(), null, null);
        Path installer = artifacts.resolve("Chat-" + TARGET + (windows ? ".msi" : ".dmg"));
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            HttpsServer service = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            service.setHttpsConfigurator(new HttpsConfigurator(ssl));
            service.setExecutor(workers);
            service.createContext("/releases/latest/download/chat-update.txt",
                    exchange -> send(exchange, artifacts.resolve("chat-update.txt")));
            service.createContext("/releases/download/v" + TARGET + "/" + installer.getFileName(),
                    exchange -> send(exchange, installer));
            service.start();
            List<Process> launched = new ArrayList<>();
            try {
                int port = service.getAddress().getPort();
                Process first = launch(launcher, test, fixture, store, agent, "first", port);
                launched.add(first);
                await("第一个窗口", () -> content(test.resolve("windows-first")).equals("1 " + INITIAL));
                if (windows) {
                    launched.add(launch(launcher, test, fixture, store, agent, "second", port));
                    await("第二个窗口", () -> content(test.resolve("windows-second")).equals("1 " + INITIAL));
                } else {
                    new ProcessBuilder("/usr/bin/open", "-a", "Finder").start().waitFor();
                    Thread.sleep(500);
                    new ProcessBuilder("/usr/bin/open", launcher.getParent().getParent().getParent().toString())
                            .start().waitFor();
                    Thread.sleep(500);
                    new ProcessBuilder("/usr/bin/open", launcher.getParent().getParent().getParent().toString())
                            .start().waitFor();
                    await("第二个窗口", () -> content(test.resolve("windows-first")).equals("2 " + INITIAL));
                }
                await("离线服务", () -> Files.exists(fixture.resolve("server.ready")));
                account(fixture, true);
                Files.createFile(test.resolve("accept"));
                await("安装前等待其他窗口", () -> Files.exists(test.resolve("waiting-for-windows")));
                Files.createFile(test.resolve("close-other"));
                if (windows) {
                    await("额外进程已关闭", () -> !launched.getLast().isAlive());
                } else {
                    await("额外窗口已关闭", () -> content(test.resolve("windows-first")).equals("1 " + INITIAL));
                }
                Files.createFile(test.resolve("continue"));
                await("原客户端退出", () -> !first.isAlive());
                Path app = windows ? launcher.getParent().resolve("app")
                        : launcher.getParent().getParent().resolve("app");
                await("安装版本 " + TARGET, () -> Files.exists(app.resolve("chat-" + TARGET + ".jar"))
                        && !Files.exists(fixture.resolve("updates/installing")));
                if (windows) {
                    await("新版登录窗口", () -> content(test.resolve("windows-first")).equals("1 " + TARGET));
                    await("新版离线服务", () -> Files.exists(fixture.resolve("server.ready")));
                    account(fixture, false);
                } else {
                    await("自动重开 Chat", () -> appProcesses(launcher).stream().anyMatch(ProcessHandle::isAlive));
                    // Launch Services does not forward the initial test JVM options for the new process.
                    // Verify the installed runtime against the same isolated offline database separately.
                    Path runtimeJava = launcher.getParent().getParent().resolve("runtime/Contents/Home/bin/java");
                    try (var jars = Files.newDirectoryStream(app, "*.jar")) {
                        String classpath = java.util.stream.StreamSupport.stream(jars.spliterator(), false)
                                .map(Path::toString).collect(java.util.stream.Collectors.joining(":"));
                        Process local = new ProcessBuilder(runtimeJava.toString(), "-cp", classpath, "chat.server.LocalServer",
                                fixture.toString()).redirectErrorStream(true).redirectOutput(test.resolve("server-after.log").toFile())
                                .start();
                        launched.add(local);
                        await("新版离线服务", () -> Files.exists(fixture.resolve("server.ready")));
                        account(fixture, false);
                    }
                }
                System.out.println("OTA 1.0.4 -> 1.0.5: multi-window wait, installer upgrade, restart and offline login passed");
            } finally {
                service.stop(0);
                appProcesses(launcher).forEach(ProcessHandle::destroy);
                launched.forEach(Process::destroy);
            }
        }
    }

    private static List<ProcessHandle> appProcesses(Path launcher) {
        return ProcessHandle.allProcesses().filter(process -> process.info().command()
                .map(command -> Path.of(command).equals(launcher)).orElse(false)).toList();
    }

    private static String content(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException ex) {
            return "";
        }
    }

    private static void await(String step, BooleanSupplier check) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(75).toNanos();
        do {
            if (check.getAsBoolean()) {
                return;
            }
            Thread.sleep(160);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("超时：" + step);
    }

    private static void send(com.sun.net.httpserver.HttpExchange exchange, Path file) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(200, Files.size(file));
            Files.copy(file, exchange.getResponseBody());
        }
    }

    private static void createCertificate(Path store) throws Exception {
        var tool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
        Process process = new ProcessBuilder(tool.toString(), "-genkeypair", "-alias", "trial", "-keyalg", "RSA",
                "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", "trial-only", "-keypass",
                "trial-only", "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1", "-validity", "1")
                .inheritIO().start();
        if (process.waitFor() != 0) {
            throw new IOException("无法创建本地 HTTPS 测试证书");
        }
    }

    private static Process launch(Path launcher, Path trial, Path offline, Path store, Path agent, String role,
                                  int port) throws IOException {
        var process = new ProcessBuilder(launcher.toString()).redirectErrorStream(true)
                .redirectOutput(trial.resolve("chat-" + role + ".log").toFile());
        process.environment().put("JAVA_TOOL_OPTIONS", String.join(" ",
                quote("-javaagent:" + agent), quote("-Dchat.ota.smoke=" + trial), "-Dchat.ota.role=" + role,
                "-Djava.util.prefs.PreferencesFactory=UpdateSmokeAgent$TestPreferences",
                quote("-Dchat.offline.directory=" + offline), "-Dchat.online.endpoint=127.0.0.1:1",
                "-Dchat.update.repository=https://127.0.0.1:" + port,
                quote("-Djavax.net.ssl.trustStore=" + store), "-Djavax.net.ssl.trustStorePassword=trial-only"));
        return process.start();
    }

    private static String quote(String option) {
        return "\"" + option + "\"";
    }

    private static void account(Path fixture, boolean register) throws IOException {
        List<String> ready = Files.readAllLines(fixture.resolve("server.ready"));
        try (var socket = new Socket("127.0.0.1", Integer.parseInt(ready.getFirst()))) {
            socket.setSoTimeout(5000);
            var reader = Wire.reader(socket.getInputStream());
            var out = socket.getOutputStream();
            Wire.send(out, Msg.of("local_auth").put("token", ready.getLast()));
            if (!"local_ready".equals(Wire.read(reader).type())) {
                throw new IOException("离线服务握手失败");
            }
            Wire.send(out, Msg.of(register ? "register" : "login").put("username", "ota-trial")
                    .put("password", "trial-only"));
            if (!Wire.read(reader).bool("ok")) {
                throw new IOException("试装账号" + (register ? "注册" : "升级后登录") + "失败");
            }
        }
    }
}
