package chat.server;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

final class LineGate extends InputStream {
    private static final int MAX_LINE_BYTES = 1024 * 1024;
    private final InputStream in;
    private volatile boolean raw;
    private int lineBytes;

    LineGate(InputStream in) {
        // JSON and file data share this buffer. Stop each decoder read at the newline
        // so that openRaw() can deliver every byte following the file header.
        this.in = new BufferedInputStream(in);
    }

    void openRaw() {
        raw = true;
    }

    @Override
    public int read() throws IOException {
        int one = in.read();
        if (!raw && one >= 0) {
            if (one == '\n') {
                lineBytes = 0;
            } else if (++lineBytes > MAX_LINE_BYTES) {
                throw new IOException("消息超过长度限制");
            }
        }
        return one;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (raw) {
            return in.read(b, off, len);
        }
        if (len <= 0) {
            return 0;
        }
        int count = 0;
        while (count < len) {
            int one = read();
            if (one < 0) {
                return count == 0 ? -1 : count;
            }
            b[off + count] = (byte) one;
            count++;
            if (one == '\n') {
                break;
            }
        }
        return count;
    }

    @Override
    public int available() throws IOException {
        if (!raw) {
            return 0;
        }
        return in.available();
    }
}
