package chat.server;

import chat.protocol.Msg;
import chat.protocol.Wire;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class LineGateTest {
    @Test
    void bufferedJsonLeavesBinaryPayloadIntactAcrossUtf8AndBufferBoundaries() throws IOException {
        var stream = new ByteArrayOutputStream();
        Wire.send(stream, Msg.of("local_auth").put("token", "fixture"));
        String name = "群聊🙂".repeat(3000);
        Wire.send(stream, Msg.of("file_hello").put("username", name));
        byte[] payload = new byte[1024 * 1024 + 1];
        payload[0] = -1;
        payload[1] = 10;
        payload[2] = 13;
        payload[payload.length - 1] = 42;
        stream.write(payload);

        LineGate gate = new LineGate(new ByteArrayInputStream(stream.toByteArray()));
        var reader = Wire.reader(gate);
        assertEquals("local_auth", Wire.read(reader).type());
        assertEquals(name, Wire.read(reader).str("username"));
        gate.openRaw();
        assertArrayEquals(payload, gate.readAllBytes());
    }

    @Test
    void bufferedJsonStillEnforcesPerLineLimit() {
        var gate = new LineGate(new ByteArrayInputStream(new byte[1024 * 1024 + 1]));
        assertThrows(IOException.class, Wire.reader(gate)::readLine);
    }
}
