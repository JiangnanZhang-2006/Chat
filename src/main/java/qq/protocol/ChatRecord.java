package qq.protocol;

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
        boolean read) {
}
