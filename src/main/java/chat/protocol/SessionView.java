package chat.protocol;

public record SessionView(
        String username,
        String color,
        boolean online,
        String preview,
        long time,
        int unread,
        Avatar avatar) {
    public SessionView {
        if (avatar == null) {
            avatar = Avatar.NONE;
        }
    }
}
