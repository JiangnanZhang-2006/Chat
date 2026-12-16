package chat.protocol;

public final class ChatTexts {
    public static final String REQUEST = "申请添加你为好友";
    public static final String ACCEPTED = "已同意";
    public static final String REJECTED = "已拒绝";
    public static final long RECALL_MS = 120_000L;

    public static String notice(String from, boolean mine) {
        if (mine) {
            return "你撤回了一条消息";
        }
        String name = from == null ? "" : from;
        return name + "撤回了一条消息";
    }

    private ChatTexts() {
    }

    public static String quoteSummary(String kind, String body, String filename) {
        if ("file".equals(kind)) {
            String name = filename == null || filename.isEmpty() ? (body == null ? "" : body) : filename;
            return "[文件] " + name;
        }
        if ("text".equals(kind) && Transcript.parse(body) != null) {
            return "聊天记录";
        }
        return firstLine(body);
    }

    public static String firstLine(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String first = "";
        boolean more = false;
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (first.isEmpty()) {
                first = trimmed;
                continue;
            }
            more = true;
            break;
        }
        if (first.length() > 200) {
            first = first.substring(0, 200);
            more = true;
        }
        if (!more || first.endsWith("...") || first.endsWith("…")) {
            return first;
        }
        return first + "...";
    }

    public static String preview(String kind, String body, String filename, boolean mine) {
        if ("file".equals(kind)) {
            String name = filename == null ? "" : filename;
            return "[文件] " + name;
        }
        if ("text".equals(kind) && Transcript.parse(body) != null) {
            return "聊天记录";
        }
        return cardBody(kind, body, mine);
    }

    public static String cardBody(String kind, String body, boolean mine) {
        if (body == null) {
            return "";
        }
        if (!mine) {
            return body;
        }
        if ("request".equals(kind) && REQUEST.equals(body)) {
            return "申请添加对方为好友";
        }
        if ("group_invite".equals(kind) && body.startsWith("邀请你加入")) {
            return "邀请对方加入" + body.substring("邀请你加入".length());
        }
        return body;
    }

    public static String fileLine(String status, long length, boolean mine) {
        if (status == null) {
            return size(length);
        }
        return switch (status) {
            case "waiting" -> "等待接收";
            case "cancelled" -> "已取消";
            case "offline" -> mine ? "对方不在线" : "我方不在线";
            case "unreceived" -> mine ? "对方未接收" : "我方未接收";
            case "sender_left" -> mine ? "我方离线，已取消" : "对方离线，已取消";
            case "transferring" -> "传输中";
            case "failed" -> "传输失败";
            default -> size(length);
        };
    }

    public static String groupFileSummary(int pending) {
        if (pending <= 0) {
            return "全部已接收";
        }
        return pending + "人未接收";
    }

    public static String fileState(String status) {
        if ("done".equals(status)) {
            return "已接收";
        }
        return fileLine(status, 0, true);
    }

    public static String size(long length) {
        if (length < 1024) {
            return length + " B";
        }
        return String.format("%.1f KB", length / 1024.0);
    }
}
