package chat.protocol;

public record GroupLine(
        String id,
        String from,
        long time,
        String kind,
        String body,
        String target,
        int unread,
        String filename,
        long length,
        String fileStatus,
        int pending,
        int waiting,
        Quote quote,
        String pieceQuotes) {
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
        if (filename == null) {
            filename = "";
        }
        if (fileStatus == null) {
            fileStatus = "";
        }
        if (quote == null) {
            quote = Quote.NONE;
        }
        if (pieceQuotes == null) {
            pieceQuotes = "";
        }
    }

    public GroupLine(String id, String from, long time, String kind, String body, String target, int unread,
                     String filename, long length, String fileStatus, int pending, int waiting) {
        this(id, from, time, kind, body, target, unread, filename, length, fileStatus, pending, waiting, Quote.NONE, "");
    }

    public GroupLine(String id, String from, long time, String kind, String body, String target, int unread) {
        this(id, from, time, kind, body, target, unread, "", 0L, "", 0, 0);
    }
}
