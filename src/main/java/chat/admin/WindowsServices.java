package chat.admin;

import chat.admin.ServiceStack.Service;
import chat.client.Endpoint;
import chat.protocol.Wire;
import chat.server.ServerMain;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

final class WindowsServices implements ServiceStack.Operations {
    static final String EXTERNAL_CHAT_NOTICE = "6767 已由其他进程监听。请在维护窗口先停止手动启动的 Chat。";
    private static final int OUTPUT_LIMIT = 2 * 1024 * 1024;
    private static final String LOOPBACK = "127.0.0.1";
    private final ManagerSettings settings;
    private final ManagerLog logs;
    private final Path data;
    private Child chat;
    private Child tunnel;

    WindowsServices(ManagerSettings settings, ManagerLog logs, Path data) {
        this.settings = settings;
        this.logs = logs;
        this.data = data;
    }

    @Override
    public void checkHandoff() throws IOException {
        if (!alive(chat) && chatPortOccupied()) {
            throw new IOException(EXTERNAL_CHAT_NOTICE);
        }
    }

    boolean externalChat() {
        return !alive(chat) && chatPortOccupied();
    }

    @Override
    public boolean running(Service service) throws IOException {
        return switch (service) {
            case MYSQL -> mysqlRunning();
            case CHAT -> alive(chat);
            case TUNNEL -> alive(tunnel);
        };
    }

    @Override
    public void start(Service service) throws IOException {
        switch (service) {
            case MYSQL -> mysqlCommand("start");
            case CHAT -> startChat();
            case TUNNEL -> startTunnel();
        }
    }

    @Override
    public void stop(Service service) throws IOException {
        switch (service) {
            case MYSQL -> {
                if (mysqlRunning()) {
                    mysqlCommand("stop");
                }
            }
            case CHAT -> closeControlPipe(chat, service);
            case TUNNEL -> closeControlPipe(tunnel, service);
        }
    }

    private void startChat() throws IOException {
        checkHandoff();
        var builder = javaCommand("chat.server.ServerMain", "--tls", settings.keystore(), "--managed");
        builder.command().add(1, "-Dchat.db.config=" + settings.database());
        String password = readSecret(settings.keystorePasswordFile(), "TLS 密钥库密码");
        builder.environment().put("CHAT_TLS_KEYSTORE_PASSWORD", password);
        logs.record(Service.CHAT, "正在启动 Chat 服务端");
        chat = launch(builder, Service.CHAT, password, ServerMain.MANAGED_READY);
        try {
            for (int i = 0; i < 20 && alive(chat); i++) {
                if (chat.ready().await(1, TimeUnit.SECONDS) && alive(chat)) {
                    return;
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("等待 Chat 启动时中断", ex);
        }
        throw new IOException("Chat 服务端未就绪，请查看 Chat 日志");
    }

    private void startTunnel() throws IOException {
        Endpoint endpoint = Endpoint.online(settings.cloudAddress());
        if (probe(endpoint)) {
            throw new IOException("云端地址已有响应。请先在 SakuraLauncher 停止同一条 Chat 隧道。");
        }
        Path directory = Files.createDirectories(data.resolve("frpc-runtime"));
        if (Files.exists(directory.resolve("frpc.ini"))) {
            throw new IOException("专用 frpc 工作目录已有 frpc.ini。请移出该文件以免启动未配置的隧道。");
        }
        String token = readSecret(settings.tokenFile(), "樱花访问密钥");
        var builder = javaCommand(ManagedTunnel.class.getName(), settings.frpc());
        builder.directory(directory.toFile());
        builder.environment().put("NATFRP_TOKEN", token);
        builder.environment().put("NATFRP_TARGET", settings.tunnelId());
        logs.record(Service.TUNNEL, "正在启动专用 frpc");
        tunnel = launch(builder, Service.TUNNEL, token, null);
        for (int i = 0; i < 12 && alive(tunnel); i++) {
            if (probe(endpoint) && alive(tunnel)) {
                logs.record(Service.TUNNEL, "云端连接检测通过");
                return;
            }
            pause(800);
        }
        throw new IOException("樱花隧道未通过云端连接检测，请查看隧道日志");
    }

    private static boolean probe(Endpoint endpoint) {
        try {
            endpoint.probe();
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private Child launch(ProcessBuilder builder, Service service, String secret, String readyLine) throws IOException {
        Process process = builder.redirectErrorStream(true).start();
        var ready = new CountDownLatch(1);
        Thread.startVirtualThread(() -> {
            try (var reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.equals(readyLine)) {
                        ready.countDown();
                    }
                    logs.record(service, LocalDate.now(), LocalTime.now().withNano(0) + "  " + line, secret);
                }
                logs.record(service, "进程已退出，退出码 " + process.waitFor());
            } catch (IOException ex) {
                logs.record(service, "无法继续读取进程输出");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        return new Child(process, ready);
    }

    private record Child(Process process, CountDownLatch ready) {}

    private static boolean alive(Child child) {
        return child != null && child.process().isAlive();
    }

    private void closeControlPipe(Child child, Service service) throws IOException {
        if (!alive(child)) {
            return;
        }
        try {
            child.process().getOutputStream().close();
        } catch (IOException ex) {
            if (alive(child)) {
                throw new IOException(service.label + "控制管道无法关闭", ex);
            }
        }
        try {
            if (!child.process().waitFor(12, TimeUnit.SECONDS)) {
                throw new IOException(service.label + "未在时限内停止");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("等待 " + service.label + " 停止时中断", ex);
        }
    }

    private boolean mysqlRunning() throws IOException {
        if (!distributionRunning()) {
            return false;
        }
        var result = capture(wsl(false, "systemctl", "is-active", "mysql.service"));
        return switch (result.text().strip()) {
            case "active", "activating", "deactivating", "reloading" -> true;
            case "inactive", "failed" -> false;
            default -> throw new IOException("无法读取 WSL 中 mysql.service 的状态");
        };
    }

    private void mysqlCommand(String action) throws IOException {
        logs.record(Service.MYSQL, "start".equals(action) ? "正在启动 mysql.service" : "正在停止 mysql.service");
        var result = capture(wsl(true, "systemctl", action, "mysql.service"));
        if (!result.text().isBlank()) {
            for (String line : result.text().lines().toList()) {
                logs.record(Service.MYSQL, line);
            }
        }
        if (result.code() != 0) {
            throw new IOException("无法" + ("start".equals(action) ? "启动" : "停止")
                    + " MySQL，请查看 MySQL 日志");
        }
    }

    void syncMysqlJournal() throws IOException {
        if (!distributionRunning()) {
            return;
        }
        Path cursorFile = data.resolve("mysql-" + settings.distribution() + ".cursor");
        String previous = Files.isRegularFile(cursorFile) ? Files.readString(cursorFile).strip() : "";
        var result = capture(wsl(true, mysqlJournalCommand(previous)));
        if (result.code() != 0) {
            throw new IOException("无法读取 mysql.service 日志");
        }
        String current = previous;
        for (String line : result.text().lines().toList()) {
            if (line.startsWith("-- cursor: ")) {
                current = line.substring("-- cursor: ".length()).strip();
            } else {
                recordMysqlLine(line);
            }
        }
        if (!current.isEmpty() && !current.equals(previous)) {
            Files.writeString(cursorFile, current);
        }
        syncMysqlErrorFile();
    }

    static String[] mysqlJournalCommand(String previous) {
        String start = previous.isEmpty() ? "--since=7 days ago" : "--after-cursor=" + previous;
        return new String[]{"journalctl", "-u", "mysql.service", "--no-pager", "--quiet",
                start, "-n", "1000", "-o", "short-iso", "--show-cursor"};
    }

    private void syncMysqlErrorFile() throws IOException {
        var result = capture(wsl(true, "tail", "-n", "1000", "/var/log/mysql/error.log"));
        if (result.code() != 0 || result.text().isBlank()) {
            return;
        }
        Path bookmark = data.resolve("mysql-error-" + settings.distribution() + ".cursor");
        String previous = Files.isRegularFile(bookmark) ? Files.readString(bookmark).strip() : "";
        var lines = result.text().lines().filter(line -> !line.isBlank()).toList();
        int firstNew = 0;
        for (int index = lines.size() - 1; index >= 0; index--) {
            if (fingerprint(lines.get(index)).equals(previous)) {
                firstNew = index + 1;
                break;
            }
        }
        if (firstNew < lines.size()) {
            lines.subList(firstNew, lines.size()).forEach(this::recordMysqlLine);
            Files.writeString(bookmark, fingerprint(lines.getLast()));
        }
    }

    private void recordMysqlLine(String line) {
        if (line.length() > 10) {
            try {
                logs.record(Service.MYSQL, LocalDate.parse(line.substring(0, 10)), line, "");
            } catch (DateTimeParseException ignored) {
                // The journal also emits separators and notices without dates.
            }
        }
    }

    private static String fingerprint(String line) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(line.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private boolean distributionRunning() throws IOException {
        var result = capture(List.of(wslExe(), "--list", "--running", "--quiet"));
        if (result.code() != 0) {
            throw new IOException("无法列出正在运行的 WSL 发行版");
        }
        return result.text().lines().map(String::strip)
                .anyMatch(name -> name.equalsIgnoreCase(settings.distribution()));
    }

    private ArrayList<String> wsl(boolean root, String... args) {
        var command = new ArrayList<>(List.of(wslExe(), "-d", settings.distribution()));
        if (root) {
            command.addAll(List.of("-u", "root"));
        }
        command.add("--exec");
        command.addAll(List.of(args));
        return command;
    }

    private static String wslExe() {
        return Path.of(System.getenv("SystemRoot"), "System32", "wsl.exe").toString();
    }

    private static ProcessBuilder javaCommand(String entry, String... args) {
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(value -> Path.of(value).toAbsolutePath().normalize().toString())
                .collect(Collectors.joining(File.pathSeparator));
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-Dfile.encoding=UTF-8", "-cp", classpath, entry));
        command.addAll(List.of(args));
        return new ProcessBuilder(command);
    }

    private static String readSecret(String path, String description) throws IOException {
        if (Files.size(Path.of(path)) > 4096) {
            throw new IOException(description + "文件过大");
        }
        String result = Files.readString(Path.of(path)).strip();
        if (result.isEmpty() || result.indexOf('\0') >= 0 || result.lines().count() != 1) {
            throw new IOException(description + "文件须包含单行 UTF-8 纯文本");
        }
        return result;
    }

    private static boolean chatPortOccupied() {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(LOOPBACK, Wire.PORT), 300);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private record Result(int code, String text) {}

    private static Result capture(List<String> command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        var output = new FutureTask<>(() -> {
            try (var input = process.getInputStream()) {
                return input.readNBytes(OUTPUT_LIMIT + 1);
            }
        });
        Thread.startVirtualThread(output);
        try {
            process.getOutputStream().close();
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                throw new IOException("WSL 命令响应超时");
            }
            byte[] bytes = output.get(2, TimeUnit.SECONDS);
            if (bytes.length > OUTPUT_LIMIT) {
                throw new IOException("WSL 命令输出过大");
            }
            return new Result(process.exitValue(), decodeOutput(bytes));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("WSL 命令中断", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IOException("无法读取 WSL 命令输出", ex);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    static String decodeOutput(byte[] bytes) {
        if (bytes.length >= 2 && bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe) {
            return new String(bytes, StandardCharsets.UTF_16);
        }
        for (int i = 1; i < bytes.length; i += 2) {
            if (bytes[i] == 0) {
                return new String(bytes, StandardCharsets.UTF_16LE);
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void pause(long millis) throws IOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("等待隧道启动时中断", ex);
        }
    }
}
