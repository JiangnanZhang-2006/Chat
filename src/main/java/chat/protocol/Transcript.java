package chat.protocol;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Transcript {
    public enum Kind {
        TEXT,
        FILE,
        NESTED
    }

    public record Piece(String timeText, String username, String body, Kind kind, String filename, Transcript nested) {
    }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern HEADER = Pattern.compile("^\\[(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\\](.+):$");
    private static final Pattern FILE = Pattern.compile("^\\[文件: (.+)\\]$");
    private static final String INDENT = "  ";

    private final List<Piece> pieces;

    private Transcript(List<Piece> pieces) {
        this.pieces = pieces;
    }

    public List<Piece> pieces() {
        return pieces;
    }

    public List<String> previews(int limit) {
        List<String> lines = new ArrayList<>();
        for (Piece piece : pieces) {
            if (lines.size() >= limit) {
                break;
            }
            String value = switch (piece.kind) {
                case FILE -> piece.filename;
                case NESTED -> "聊天记录";
                case TEXT -> firstLine(piece.body);
            };
            lines.add(piece.username + ": " + value);
        }
        return lines;
    }

    public static Transcript parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (text.isEmpty()) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        List<Piece> pieces = new ArrayList<>();
        int index = 0;
        while (index < lines.length) {
            Header header = header(lines[index]);
            if (header == null) {
                return null;
            }
            index++;
            List<String> body = new ArrayList<>();
            while (index < lines.length) {
                if (header(lines[index]) != null) {
                    break;
                }
                if (lines[index].isEmpty() && index + 1 < lines.length && header(lines[index + 1]) != null) {
                    index++;
                    break;
                }
                body.add(lines[index]);
                index++;
            }
            String joined = String.join("\n", body);
            String filename = filename(joined);
            if (filename != null) {
                pieces.add(new Piece(header.timeText, header.username, joined, Kind.FILE, filename, null));
                continue;
            }
            Transcript nested = nested(joined);
            if (nested != null) {
                pieces.add(new Piece(header.timeText, header.username, joined, Kind.NESTED, "", nested));
                continue;
            }
            pieces.add(new Piece(header.timeText, header.username, joined, Kind.TEXT, "", null));
        }
        if (pieces.isEmpty()) {
            return null;
        }
        return new Transcript(Collections.unmodifiableList(pieces));
    }

    public static String fileLine(String filename) {
        return "[文件: " + (filename == null ? "" : filename) + "]";
    }

    public static String indent(String text) {
        return shift(text, true);
    }

    public static String outdent(String text) {
        return shift(text, false);
    }

    private static String shift(String text, boolean inward) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int index = 0; index < lines.length; index++) {
            if (index > 0) {
                out.append('\n');
            }
            String line = lines[index];
            if (line.isEmpty()) {
                continue;
            }
            if (inward) {
                out.append(INDENT).append(line);
            } else if (line.startsWith(INDENT)) {
                out.append(line.substring(INDENT.length()));
            } else {
                out.append(line);
            }
        }
        return out.toString();
    }

    private static Transcript nested(String body) {
        if (body.isEmpty()) {
            return null;
        }
        String[] lines = body.split("\n", -1);
        StringBuilder dedented = new StringBuilder();
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            if (!line.isEmpty()) {
                if (!line.startsWith(INDENT)) {
                    return null;
                }
                line = line.substring(INDENT.length());
            }
            if (index > 0) {
                dedented.append('\n');
            }
            dedented.append(line);
        }
        return parse(dedented.toString());
    }

    private static String filename(String body) {
        Matcher matcher = FILE.matcher(body);
        if (!matcher.matches()) {
            return null;
        }
        return matcher.group(1);
    }

    private static Header header(String line) {
        Matcher matcher = HEADER.matcher(line);
        if (!matcher.matches()) {
            return null;
        }
        String timeText = matcher.group(1);
        try {
            LocalDateTime.parse(timeText, CLOCK);
        } catch (DateTimeParseException ex) {
            return null;
        }
        String username = matcher.group(2).trim();
        if (username.isEmpty()) {
            return null;
        }
        return new Header(timeText, username);
    }

    private static String firstLine(String body) {
        if (body == null || body.isEmpty()) {
            return "";
        }
        int split = body.indexOf('\n');
        if (split < 0) {
            return body;
        }
        return body.substring(0, split);
    }

    private record Header(String timeText, String username) {
    }
}
