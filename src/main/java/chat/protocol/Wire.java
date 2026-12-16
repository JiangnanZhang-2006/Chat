package chat.protocol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class Wire {
    public static final int PORT = 6767;

    private Wire() {
    }

    public static void send(OutputStream out, Msg msg) throws IOException {
        synchronized (out) {
            out.write(msg.toJson().getBytes(StandardCharsets.UTF_8));
            out.write('\n');
            out.flush();
        }
    }

    public static BufferedReader reader(InputStream in) {
        return new BufferedReader(new InputStreamReader(new OneByteStream(in), StandardCharsets.UTF_8), 1);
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

    // 文件字节紧跟在 JSON 行后面，解码器不能把它们提前读进缓冲。
    private static final class OneByteStream extends InputStream {
        private final InputStream in;

        private OneByteStream(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            return in.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length <= 0) {
                return 0;
            }
            int value = in.read();
            if (value < 0) {
                return -1;
            }
            buffer[offset] = (byte) value;
            return 1;
        }
    }
}
