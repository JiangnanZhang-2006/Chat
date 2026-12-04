package qq.protocol;

public record SessionView(
        String username,
        String color,
        boolean online,
        String preview,
        long time,
        int unread) {
}
