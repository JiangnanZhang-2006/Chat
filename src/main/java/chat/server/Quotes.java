package chat.server;

import chat.protocol.ChatRecord;
import chat.protocol.ChatTexts;
import chat.protocol.Msg;
import chat.protocol.PieceQuotes;
import chat.protocol.Quote;
import chat.server.db.Database;
import chat.server.db.GroupDatabase;

import java.sql.SQLException;

final class Quotes {
    private Quotes() {
    }

    static Quote read(Msg msg) {
        if (msg == null) {
            return Quote.NONE;
        }
        Quote quote = new Quote(msg.str("quoteId"), msg.str("quoteName"), msg.str("quoteText"), msg.bool("quoteGone"));
        return quote.present() ? quote : Quote.NONE;
    }

    static String pieces(Msg msg) {
        if (msg == null) {
            return "";
        }
        return PieceQuotes.clean(msg.str("pieceQuotes"));
    }

    static Quote direct(Database database, String me, String to, Quote client) throws SQLException {
        if (client == null || !client.present()) {
            return Quote.NONE;
        }
        if (client.id().isEmpty() || me == null || to == null) {
            return client;
        }
        ChatRecord original = database.findMessage(client.id());
        if (original == null || !samePair(original, me, to)) {
            return client;
        }
        return fromRecord(original);
    }

    static Quote room(GroupDatabase groups, String groupId, Quote client) throws SQLException {
        if (client == null || !client.present()) {
            return Quote.NONE;
        }
        if (client.id().isEmpty() || groupId == null || groupId.isEmpty()) {
            return client;
        }
        GroupDatabase.StoredLine line = groups.line(client.id());
        if (line == null || !groupId.equals(groups.groupOfLine(client.id()))) {
            return client;
        }
        if ("recall".equals(line.kind())) {
            return Quote.gone(line.id());
        }
        if ("text".equals(line.kind()) || "file".equals(line.kind())) {
            return Quote.of(line.id(), line.from(), ChatTexts.quoteSummary(line.kind(), line.body(), line.body()));
        }
        return client;
    }

    private static Quote fromRecord(ChatRecord original) {
        if ("recall".equals(original.kind())) {
            return Quote.gone(original.id());
        }
        if ("text".equals(original.kind()) || "file".equals(original.kind())) {
            return Quote.of(original.id(), original.from(),
                    ChatTexts.quoteSummary(original.kind(), original.body(), original.filename()));
        }
        return Quote.NONE;
    }

    private static boolean samePair(ChatRecord record, String left, String right) {
        return (left.equals(record.from()) && right.equals(record.to()))
                || (left.equals(record.to()) && right.equals(record.from()));
    }
}
