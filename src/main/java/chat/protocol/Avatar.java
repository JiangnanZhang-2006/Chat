package chat.protocol;

public record Avatar(String mime, String data) {
    public static final Avatar NONE = new Avatar("", "");

    public Avatar {
        if (mime == null) {
            mime = "";
        }
        if (data == null) {
            data = "";
        }
    }

    public boolean present() {
        return !mime.isEmpty() && !data.isEmpty();
    }
}
