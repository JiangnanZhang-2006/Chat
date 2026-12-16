package chat.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class PieceQuotes {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record Entry(int index, Quote quote, String inner) {
        public Entry {
            if (quote == null) {
                quote = Quote.NONE;
            }
            if (inner == null) {
                inner = "";
            }
        }
    }

    private PieceQuotes() {
    }

    public static String write(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        ArrayNode array = MAPPER.createArrayNode();
        for (Entry entry : entries) {
            if (entry == null) {
                continue;
            }
            String inner = clean(entry.inner());
            if (!entry.quote().present() && inner.isEmpty()) {
                continue;
            }
            ObjectNode node = array.addObject();
            node.put("i", entry.index());
            node.put("id", entry.quote().id());
            node.put("name", entry.quote().gone() ? "" : entry.quote().name());
            node.put("text", entry.quote().gone() ? "" : entry.quote().text());
            node.put("gone", entry.quote().gone());
            if (!inner.isEmpty()) {
                node.put("inner", inner);
            }
        }
        if (array.isEmpty()) {
            return "";
        }
        return array.toString();
    }

    public static String clean(String raw) {
        List<Entry> entries = read(raw);
        if (entries == null) {
            return "";
        }
        return write(entries);
    }

    public static Quote at(String raw, int index) {
        Entry entry = find(raw, index);
        return entry == null ? Quote.NONE : entry.quote();
    }

    public static String inner(String raw, int index) {
        Entry entry = find(raw, index);
        return entry == null ? "" : entry.inner();
    }

    public static String markGone(String raw, String messageId) {
        if (raw == null || raw.isEmpty() || messageId == null || messageId.isEmpty()) {
            return raw == null ? "" : raw;
        }
        List<Entry> entries = read(raw);
        if (entries == null) {
            return raw;
        }
        boolean changed = false;
        List<Entry> next = new ArrayList<>();
        for (Entry entry : entries) {
            Quote quote = Quote.fade(entry.quote(), messageId);
            String inner = markGone(entry.inner(), messageId);
            if (!quote.equals(entry.quote()) || !inner.equals(entry.inner())) {
                changed = true;
            }
            next.add(new Entry(entry.index(), quote, inner));
        }
        if (!changed) {
            return raw;
        }
        return write(next);
    }

    private static Entry find(String raw, int index) {
        List<Entry> entries = read(raw);
        if (entries == null) {
            return null;
        }
        for (Entry entry : entries) {
            if (entry.index() == index) {
                return entry;
            }
        }
        return null;
    }

    private static List<Entry> read(String raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        try {
            JsonNode node = MAPPER.readTree(raw);
            if (!node.isArray()) {
                return null;
            }
            List<Entry> entries = new ArrayList<>();
            for (JsonNode item : node) {
                if (!item.isObject()) {
                    continue;
                }
                int index = item.path("i").asInt(-1);
                if (index < 0) {
                    continue;
                }
                Quote quote = new Quote(
                        text(item, "id"),
                        text(item, "name"),
                        text(item, "text"),
                        item.path("gone").asBoolean(false));
                entries.add(new Entry(index, quote.present() ? quote : Quote.NONE, text(item, "inner")));
            }
            return entries;
        } catch (IOException ex) {
            return null;
        }
    }

    private static String text(JsonNode item, String key) {
        JsonNode value = item.get(key);
        if (value == null || !value.isTextual()) {
            return "";
        }
        return value.asText();
    }
}
