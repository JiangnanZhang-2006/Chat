package chat.protocol;

public record ChatRecord(
        String id,
        String from,
        String to,
        long time,
        String kind,
        String body,
        String filename,
        long length,
        String fileStatus,
        boolean read,
        Quote quote,
        String pieceQuotes) {
    public ChatRecord {
        if (quote == null) {
            quote = Quote.NONE;
        }
        if (pieceQuotes == null) {
            pieceQuotes = "";
        }
    }

    public ChatRecord(String id, String from, String to, long time, String kind, String body, String filename,
                      long length, String fileStatus, boolean read) {
        this(id, from, to, time, kind, body, filename, length, fileStatus, read, Quote.NONE, "");
    }
}
