package chat.protocol;

public record Outgoing(String text, Quote quote, String pieces) {
    public Outgoing {
        if (text == null) {
            text = "";
        }
        if (quote == null) {
            quote = Quote.NONE;
        }
        if (pieces == null) {
            pieces = "";
        }
    }

    public Outgoing(String text) {
        this(text, Quote.NONE, "");
    }
}
