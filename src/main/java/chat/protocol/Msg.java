package chat.protocol;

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

    public Msg putQuote(Quote quote, String pieces) {
        Quote value = quote == null ? Quote.NONE : quote;
        node.put("quoteId", value.id());
        node.put("quoteName", value.gone() ? "" : value.name());
        node.put("quoteText", value.gone() ? "" : value.text());
        node.put("quoteGone", value.gone() && value.present());
        node.put("pieceQuotes", pieces == null ? "" : pieces);
        return this;
    }

    public Quote quote() {
        Quote value = new Quote(str("quoteId"), str("quoteName"), str("quoteText"), bool("quoteGone"));
        return value.present() ? value : Quote.NONE;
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

    public Msg putGroups(List<GroupView> groups) {
        ArrayNode array = node.putArray("groups");
        if (groups != null) {
            for (GroupView group : groups) {
                writeGroup(array.addObject(), group);
            }
        }
        return this;
    }

    public Msg putGroup(GroupView group) {
        writeGroup(node.putObject("group"), group);
        return this;
    }

    public Msg putLines(List<GroupLine> lines) {
        ArrayNode array = node.putArray("lines");
        if (lines != null) {
            for (GroupLine line : lines) {
                writeLine(array.addObject(), line);
            }
        }
        return this;
    }

    public List<GroupView> groups() {
        List<GroupView> result = new ArrayList<>();
        JsonNode value = node.get("groups");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            GroupView group = readGroup(item);
            if (group != null) {
                result.add(group);
            }
        }
        return result;
    }

    public GroupView group() {
        return readGroup(node.get("group"));
    }

    public List<GroupLine> lines() {
        List<GroupLine> result = new ArrayList<>();
        JsonNode value = node.get("lines");
        if (value == null || !value.isArray()) {
            return result;
        }
        for (JsonNode item : value) {
            GroupLine line = readLine(item);
            if (line != null) {
                result.add(line);
            }
        }
        return result;
    }

    public List<String> names(String key) {
        List<String> result = new ArrayList<>();
        JsonNode value = node.get(key);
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

    public Msg putNames(String key, List<String> names) {
        ArrayNode array = node.putArray(key);
        if (names != null) {
            for (String name : names) {
                array.add(name);
            }
        }
        return this;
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

    private static void writeGroup(ObjectNode item, GroupView group) {
        item.put("id", group.id());
        item.put("name", group.name());
        item.put("role", group.role());
        item.put("disbanded", group.disbanded());
        item.put("preview", group.preview());
        item.put("time", group.time());
        item.put("unread", group.unread());
        ArrayNode members = item.putArray("members");
        for (GroupMember member : group.members()) {
            ObjectNode node = members.addObject();
            node.put("username", member.username());
            node.put("role", member.role());
            node.put("online", member.online());
            node.put("color", member.color());
            node.put("avatarMime", member.avatar().mime());
            node.put("avatar", member.avatar().data());
        }
    }

    private static GroupView readGroup(JsonNode item) {
        if (item == null || !item.isObject()) {
            return null;
        }
        List<GroupMember> members = new ArrayList<>();
        JsonNode array = item.get("members");
        if (array != null && array.isArray()) {
            for (JsonNode member : array) {
                if (!member.isObject()) {
                    continue;
                }
                String mime = text(member, "avatarMime");
                String data = text(member, "avatar");
                Avatar avatar = mime.isEmpty() && data.isEmpty() ? Avatar.NONE : new Avatar(mime, data);
                members.add(new GroupMember(
                        text(member, "username"),
                        text(member, "role"),
                        flag(member, "online"),
                        text(member, "color"),
                        avatar));
            }
        }
        return new GroupView(
                text(item, "id"),
                text(item, "name"),
                text(item, "role"),
                flag(item, "disbanded"),
                text(item, "preview"),
                number(item, "time"),
                (int) number(item, "unread"),
                members);
    }

    private static void writeLine(ObjectNode item, GroupLine line) {
        item.put("id", line.id());
        item.put("from", line.from());
        item.put("time", line.time());
        item.put("kind", line.kind());
        item.put("body", line.body());
        item.put("target", line.target());
        item.put("unread", line.unread());
        item.put("filename", line.filename());
        item.put("length", line.length());
        item.put("fileStatus", line.fileStatus());
        item.put("pending", line.pending());
        item.put("waiting", line.waiting());
        writeQuote(item, line.quote(), line.pieceQuotes());
    }

    private static GroupLine readLine(JsonNode item) {
        if (item == null || !item.isObject()) {
            return null;
        }
        return new GroupLine(
                text(item, "id"),
                text(item, "from"),
                number(item, "time"),
                text(item, "kind"),
                text(item, "body"),
                text(item, "target"),
                (int) number(item, "unread"),
                text(item, "filename"),
                number(item, "length"),
                text(item, "fileStatus"),
                (int) number(item, "pending"),
                (int) number(item, "waiting"),
                readQuote(item),
                text(item, "pieceQuotes"));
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
        writeQuote(item, record.quote(), record.pieceQuotes());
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
                flag(item, "read"),
                readQuote(item),
                text(item, "pieceQuotes"));
    }

    private static void writeQuote(ObjectNode item, Quote quote, String pieces) {
        Quote value = quote == null ? Quote.NONE : quote;
        item.put("quoteId", value.id());
        item.put("quoteName", value.gone() ? "" : value.name());
        item.put("quoteText", value.gone() ? "" : value.text());
        item.put("quoteGone", value.gone() && value.present());
        item.put("pieceQuotes", pieces == null ? "" : pieces);
    }

    private static Quote readQuote(JsonNode item) {
        Quote value = new Quote(text(item, "quoteId"), text(item, "quoteName"), text(item, "quoteText"), flag(item, "quoteGone"));
        return value.present() ? value : Quote.NONE;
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
