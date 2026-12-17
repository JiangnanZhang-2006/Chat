package chat.admin;

import chat.admin.ServiceStack.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Pattern;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

final class ManagerLog {
    private static final long MAX_FILE = 8L * 1024 * 1024;
    private static final int MAX_LINE = 4000;
    private static final Pattern DAILY_LOG = Pattern.compile("\\d{4}-\\d{2}-\\d{2}\\.[01]\\.log");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)\\b(password|passwd|token|secret|authorization|access[_ .-]?key)\\b(\\s*[=:]\\s*).*$");
    private final Path root;
    private LocalDate lastExpiry;
    private volatile boolean writeFailed;

    ManagerLog(Path root) {
        this.root = root;
    }

    void record(Service service, String line) {
        record(service, LocalDate.now(), LocalTime.now().withNano(0) + "  " + line, "");
    }

    synchronized void record(Service service, LocalDate date, String line, String sensitiveValue) {
        if (date.isBefore(LocalDate.now().minusDays(6))) {
            return;
        }
        try {
            Path directory = Files.createDirectories(root.resolve(service.name().toLowerCase(Locale.ROOT)));
            Path latest = directory.resolve(date + ".1.log");
            if (Files.exists(latest) && Files.size(latest) >= MAX_FILE) {
                Files.move(latest, directory.resolve(date + ".0.log"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            String safe = sanitize(line, sensitiveValue);
            Files.writeString(latest, safe + "\n", StandardCharsets.UTF_8, CREATE, APPEND);
        } catch (IOException ex) {
            writeFailed = true;
        }
    }

    synchronized String read(Service service, String query) throws IOException {
        if (!LocalDate.now().equals(lastExpiry)) {
            expire();
        }
        String filter = query.toLowerCase(Locale.ROOT);
        var matches = new ArrayDeque<String>();
        for (Path file : logFiles(service)) {
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.toLowerCase(Locale.ROOT).contains(filter)) {
                        if (matches.size() == 600) {
                            matches.removeFirst();
                        }
                        matches.addLast(line);
                    }
                }
            }
        }
        String result = String.join("\n", matches);
        return writeFailed ? "有日志写入失败，请检查本地存储空间和权限。\n" + result : result;
    }

    synchronized void expire() throws IOException {
        LocalDate today = LocalDate.now();
        for (Service service : Service.values()) {
            logFiles(service);
        }
        lastExpiry = today;
    }

    private java.util.List<Path> logFiles(Service service) throws IOException {
        Path directory = root.resolve(service.name().toLowerCase(Locale.ROOT));
        if (!Files.isDirectory(directory)) {
            return java.util.List.of();
        }
        var recent = new java.util.ArrayList<Path>();
        try (var entries = Files.newDirectoryStream(directory)) {
            for (Path file : entries) {
                String name = file.getFileName().toString();
                if (!DAILY_LOG.matcher(name).matches() || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try {
                    if (LocalDate.parse(name.substring(0, 10)).isBefore(LocalDate.now().minusDays(6))) {
                        Files.deleteIfExists(file);
                    } else {
                        recent.add(file);
                    }
                } catch (DateTimeParseException ignored) {
                    // Ignore files that are not valid daily logs.
                }
            }
        }
        recent.sort(Comparator.comparing(Path::getFileName));
        return recent;
    }

    static String sanitize(String line, String sensitiveValue) {
        if (!sensitiveValue.isEmpty()) {
            line = line.replace(sensitiveValue, "[已隐藏]");
        }
        line = CREDENTIAL.matcher(line).replaceAll("$1$2[已隐藏]");
        if (line.length() <= MAX_LINE) {
            return line;
        }
        int end = Character.isHighSurrogate(line.charAt(MAX_LINE - 1)) ? MAX_LINE - 1 : MAX_LINE;
        return line.substring(0, end);
    }
}
