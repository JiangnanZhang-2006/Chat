package chat.protocol;

public record Quote(String id, String name, String text, boolean gone) {
    public static final Quote NONE = new Quote("", "", "", false);

    public Quote {
        if (id == null) {
            id = "";
        }
        if (name == null) {
            name = "";
        }
        if (text == null) {
            text = "";
        }
    }

    public static Quote of(String id, String name, String text) {
        Quote quote = new Quote(id, name, text, false);
        return quote.present() ? quote : NONE;
    }

    public static Quote gone(String id) {
        return new Quote(id, "", "", true);
    }

    public static Quote fade(Quote quote, String messageId) {
        if (quote == null || messageId == null || messageId.isEmpty() || quote.gone() || !messageId.equals(quote.id())) {
            return quote == null ? NONE : quote;
        }
        return gone(messageId);
    }

    public boolean present() {
        return gone || !name.isEmpty() || !text.isEmpty();
    }

    public String line() {
        if (gone) {
            return "引用内容已撤回";
        }
        if (name.isEmpty() && text.isEmpty()) {
            return "";
        }
        return name + ": " + text;
    }

    public static String above(Quote quote, String body) {
        String line = quote == null ? "" : quote.line();
        String text = body == null ? "" : body;
        if (line.isEmpty()) {
            return text;
        }
        if (text.isEmpty()) {
            return line;
        }
        return line + "\n" + text;
    }
}
