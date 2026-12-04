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

    public Msg putFriends(List<PersonView> friends) {
        return putPeople("friends", friends);
    }

    public Msg putPeople(String key, List<PersonView> people) {
        ArrayNode array = node.putArray(key);
        for (PersonView person : people) {
            ObjectNode item = array.addObject();
            Avatar avatar = person.avatar();
            item.put("username", person.username());
            item.put("online", person.online());
            item.put("color", person.color());
            item.put("avatarMime", avatar.mime());
            item.put("avatar", avatar.data());
        }
        return this;
    }

    public Msg putSessions(List<SessionView> sessions) {
        ArrayNode array = node.putArray("sessions");
        for (SessionView session : sessions) {
            ObjectNode item = array.addObject();
            item.put("username", session.username());
            item.put("color", session.color());
            item.put("online", session.online());
            item.put("preview", session.preview());
            item.put("time", session.time());
            item.put("unread", session.unread());
            Avatar avatar = session.avatar();
            item.put("avatarMime", avatar.mime());
            item.put("avatar", avatar.data());
        }
        return this;
    }

    public Msg putMessages(List<ChatRecord> records) {
        ArrayNode array = node.putArray("messages");
        for (ChatRecord record : records) {
            writeRecord(array.addObject(), record);
        }
        return this;
    }

    public Msg putCard(ChatRecord record) {
        if (record == null) {
            return this;
        }
        writeRecord(node.putObject("card"), record);
        return this;
    }

    public Msg putIds(List<String> ids) {
        ArrayNode array = node.putArray("ids");
        for (String id : ids) {
            array.add(id);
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

    public List<PersonView> friends() {
        return people("friends");
    }

    public List<PersonView> people(String key) {
        List<PersonView> result = new ArrayList<>();
        JsonNode value = node.get(key);
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            if (!item.isObject()) {
                continue;
            }
            String mime = text(item, "avatarMime");
            String data = text(item, "avatar");
            Avatar avatar = mime.isEmpty() && data.isEmpty() ? Avatar.NONE : new Avatar(mime, data);
            result.add(new PersonView(text(item, "username"), flag(item, "online"), text(item, "color"), avatar));
        }
        return result;
    }

    public List<SessionView> sessions() {
        List<SessionView> result = new ArrayList<>();
        JsonNode value = node.get("sessions");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            if (!item.isObject()) {
                continue;
            }
            String mime = text(item, "avatarMime");
            String data = text(item, "avatar");
            Avatar avatar = mime.isEmpty() && data.isEmpty() ? Avatar.NONE : new Avatar(mime, data);
            result.add(new SessionView(
                    text(item, "username"),
                    text(item, "color"),
                    flag(item, "online"),
                    text(item, "preview"),
                    number(item, "time"),
                    (int) number(item, "unread"),
                    avatar));
        }
        return result;
    }

    public List<ChatRecord> messages() {
        List<ChatRecord> result = new ArrayList<>();
        JsonNode value = node.get("messages");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            ChatRecord record = readRecord(item);
            if (record != null) {
                result.add(record);
            }
        }
        return result;
    }

    public ChatRecord card() {
        return readRecord(node.get("card"));
    }

    public List<String> ids() {
        List<String> result = new ArrayList<>();
        JsonNode value = node.get("ids");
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

    private static void writeRecord(ObjectNode item, ChatRecord record) {
        item.put("id", record.id());
        item.put("from", record.from());
        item.put("to", record.to());
        item.put("time", record.time());
        item.put("kind", record.kind());
        item.put("body", record.body());
        item.put("filename", record.filename());
        item.put("length", record.length());
        item.put("fileStatus", record.fileStatus());
        item.put("read", record.read());
    }

    private static ChatRecord readRecord(JsonNode item) {
        if (item == null || !item.isObject()) {
            return null;
        }
        return new ChatRecord(
                text(item, "id"),
                text(item, "from"),
                text(item, "to"),
                number(item, "time"),
                text(item, "kind"),
                text(item, "body"),
                text(item, "filename"),
                number(item, "length"),
                text(item, "fileStatus"),
                flag(item, "read"));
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

    private static long number(JsonNode item, String key) {
        JsonNode value = item.get(key);
        if (value == null || !value.isNumber()) {
            return 0L;
        }
        return value.asLong();
    }
}
