package chat.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireTest {
    @Test
    void jsonRoundTripKeepsFields() {
        Avatar picture = new Avatar("image/png", "aGVsbG8=");
        Msg msg = Msg.of("chat")
                .put("text", "你好")
                .put("seq", 42L)
                .put("ok", true)
                .putFriends(List.of(
                        new PersonView("甲", true, "#3D5A80", picture),
                        new PersonView("乙", false, "#2F6F4E", Avatar.NONE)))
                .putPeople("requests", List.of(new PersonView("丙", false, "", Avatar.NONE)));

        Msg parsed = Msg.parse(msg.toJson());

        assertEquals("chat", parsed.type());
        assertEquals("你好", parsed.str("text"));
        assertEquals(42L, parsed.lng("seq"));
        assertTrue(parsed.bool("ok"));
        assertEquals(List.of(
                new PersonView("甲", true, "#3D5A80", picture),
                new PersonView("乙", false, "#2F6F4E", Avatar.NONE)), parsed.friends());
        assertEquals(List.of(new PersonView("丙", false, "", Avatar.NONE)), parsed.people("requests"));
        assertEquals("", parsed.str("missing"));
        assertEquals(0L, parsed.lng("missing"));
        assertFalse(parsed.bool("missing"));
        assertTrue(picture.present());
        assertFalse(Avatar.NONE.present());
        assertEquals("", Avatar.NONE.mime());
        assertEquals("", Avatar.NONE.data());
    }

    @Test
    void missingPersonFieldsAreEmpty() {
        Msg parsed = Msg.parse("{\"friends\":[{\"username\":\"甲\"},{\"online\":true}]}");
        List<PersonView> people = parsed.friends();
        assertEquals(new PersonView("甲", false, "", Avatar.NONE), people.get(0));
        assertEquals(new PersonView("", true, "", Avatar.NONE), people.get(1));
        assertEquals("", people.get(0).avatar().mime());
        assertEquals("", people.get(0).avatar().data());
        assertFalse(people.get(0).avatar().present());
        assertEquals("", new Avatar(null, null).mime());
        assertEquals("", new Avatar(null, null).data());
    }

    @Test
    void wireFramesTwoLinesAndEscapesNewline() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Wire.send(out, Msg.of("chat").put("text", "第一行\n第二行"));
        Wire.send(out, Msg.of("ping").put("n", 7L));

        String raw = out.toString(StandardCharsets.UTF_8);
        assertEquals(2, raw.chars().filter(ch -> ch == '\n').count());
        assertTrue(raw.contains("\\n"));

        var reader = Wire.reader(new ByteArrayInputStream(out.toByteArray()));
        Msg first = Wire.read(reader);
        Msg second = Wire.read(reader);

        assertEquals("chat", first.type());
        assertEquals("第一行\n第二行", first.str("text"));
        assertEquals("ping", second.type());
        assertEquals(7L, second.lng("n"));
        assertEquals(null, Wire.read(reader));
    }
}
