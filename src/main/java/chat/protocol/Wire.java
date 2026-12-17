package chat.protocol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class Wire {
    public static final int PORT = 6767;
    public static final int FILE_SAVED = 1;

    private Wire() {
    }

    public static void send(OutputStream out, Msg msg) throws IOException {
        synchronized (out) {
            out.write(msg.toJson().getBytes(StandardCharsets.UTF_8));
            out.write('\n');
            out.flush();
        }
    }

    // Mixed JSON/binary connections must bound decoder reads at the header newline (see LineGate).
    public static BufferedReader reader(InputStream in) {
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    public static Msg read(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            if (!line.isEmpty()) {
                return Msg.parse(line);
            }
        }
        return null;
    }
}
