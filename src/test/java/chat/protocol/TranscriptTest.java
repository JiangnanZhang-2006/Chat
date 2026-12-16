package chat.protocol;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TranscriptTest {
    @Test
    void keepsBlankLinesInsideAMessage() {
        Transcript transcript = Transcript.parse("""
                [2026-12-08 18:10:05]admin:
                上

                下

                [2026-12-08 18:10:09]admin:
                1
                """);

        assertEquals(2, transcript.pieces().size());
        assertEquals("上\n\n下", transcript.pieces().get(0).body());
        assertEquals("1", transcript.pieces().get(1).body());
        assertEquals(List.of("admin: 上", "admin: 1"), transcript.previews(3));
    }

    @Test
    void fileLineAndPlainNameStayDifferent() {
        Transcript transcript = Transcript.parse("""
                [2026-12-08 18:10:05]admin:
                [文件: 截屏.png]

                [2026-12-08 18:10:09]admin:
                截屏.png
                """);

        assertEquals(Transcript.Kind.FILE, transcript.pieces().get(0).kind());
        assertEquals("截屏.png", transcript.pieces().get(0).filename());
        assertEquals(Transcript.Kind.TEXT, transcript.pieces().get(1).kind());
        assertEquals(List.of("admin: 截屏.png", "admin: 截屏.png"), transcript.previews(3));
    }

    @Test
    void indentMarksANestedRecord() {
        String inner = """
                [2026-12-08 18:09:01]user1:
                hello

                [2026-12-08 18:09:02]user2:
                world""";
        String outer = "[2026-12-08 18:10:05]admin:\n" + Transcript.indent(inner.strip());
        Transcript transcript = Transcript.parse(outer);

        assertEquals(Transcript.Kind.NESTED, transcript.pieces().get(0).kind());
        assertEquals(List.of("user1: hello", "user2: world"), transcript.pieces().get(0).nested().previews(3));
        assertEquals(inner.strip(), Transcript.outdent(transcript.pieces().get(0).body()));
        assertEquals(List.of("admin: 聊天记录"), transcript.previews(3));
    }

    @Test
    void mismatchStaysPlainText() {
        assertNull(Transcript.parse("hello\n\n[2026-12-08 18:10:05]admin:\n1"));
        assertNull(Transcript.parse("[2026-13-08 18:10:05]admin:\n1"));
    }
}
