package qq.protocol;

public final class ChatTexts {
    public static final String REQUEST = "申请添加你为好友";
    public static final String ACCEPTED = "已同意";
    public static final String REJECTED = "已拒绝";

    private ChatTexts() {
    }

    public static String preview(String kind, String body, String filename) {
        if ("file".equals(kind)) {
            String name = filename == null ? "" : filename;
            return "[文件] " + name;
        }
        if (body == null) {
            return "";
        }
        return body;
    }

    public static String fileLine(String status, long length) {
        if (status == null) {
            return size(length);
        }
        return switch (status) {
            case "waiting" -> "等待接收";
            case "cancelled" -> "已取消";
            case "offline" -> "对方不在线";
            case "unreceived" -> "对方未接收";
            case "transferring" -> "传输中";
            case "failed" -> "传输失败";
            default -> size(length);
        };
    }

    public static String size(long length) {
        if (length < 1024) {
            return length + " B";
        }
        return String.format("%.1f KB", length / 1024.0);
    }
}
