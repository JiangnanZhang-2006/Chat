package qq.protocol;

public record GroupLine(String id, String from, long time, String kind, String body, String target, int unread) {
    public GroupLine {
        if (id == null) {
            id = "";
        }
        if (from == null) {
            from = "";
        }
        if (kind == null) {
            kind = "";
        }
        if (body == null) {
            body = "";
        }
        if (target == null) {
            target = "";
        }
    }
}
