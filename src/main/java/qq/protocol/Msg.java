package qq.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class Msg {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ObjectNode node;

    private Msg(ObjectNode node) {
        this.node = node;
    }

    public static Msg of(String type) {
        ObjectNode created = MAPPER.createObjectNode();
        created.put("type", type);
        return new Msg(created);
    }

    public Msg put(String key, String value) {
        node.put(key, value);
        return this;
    }

    public Msg put(String key, long value) {
        node.put(key, value);
        return this;
    }

    public Msg put(String key, boolean value) {
        node.put(key, value);
        return this;
    }

    public Msg putFriends(List<FriendView> friends) {
        ArrayNode array = node.putArray("friends");
        for (FriendView friend : friends) {
            ObjectNode item = array.addObject();
            item.put("username", friend.username());
            item.put("online", friend.online());
        }
        return this;
    }

    public Msg putRequests(List<String> fromUsers) {
        ArrayNode array = node.putArray("requests");
        for (String fromUser : fromUsers) {
            array.add(fromUser);
        }
        return this;
    }

    public String type() {
        return str("type");
    }

    public String str(String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isTextual()) {
            return "";
        }
        return value.asText();
    }

    public long lng(String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isNumber()) {
            return 0L;
        }
        return value.asLong();
    }

    public boolean bool(String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isBoolean()) {
            return false;
        }
        return value.asBoolean();
    }

    public List<FriendView> friends() {
        List<FriendView> result = new ArrayList<>();
        JsonNode value = node.get("friends");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            if (!item.isObject()) {
                continue;
            }
            result.add(new FriendView(text(item, "username"), flag(item, "online")));
        }
        return result;
    }

    public List<String> requests() {
        List<String> result = new ArrayList<>();
        JsonNode value = node.get("requests");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            if (item.isTextual()) {
                result.add(item.asText());
            }
        }
        return result;
    }

    public String toJson() {
        return node.toString();
    }

    public static Msg parse(String line) {
        try {
            JsonNode parsed = MAPPER.readTree(line);
            if (!(parsed instanceof ObjectNode objectNode)) {
                throw new IllegalArgumentException("expected object");
            }
            return new Msg(objectNode);
        } catch (IOException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    private static String text(JsonNode item, String key) {
        JsonNode value = item.get(key);
        if (value == null || !value.isTextual()) {
            return "";
        }
        return value.asText();
    }

    private static boolean flag(JsonNode item, String key) {
        JsonNode value = item.get(key);
        return value != null && value.isBoolean() && value.asBoolean();
    }
}
