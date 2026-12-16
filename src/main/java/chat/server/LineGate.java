package chat.server;

import java.io.IOException;
import java.io.InputStream;

final class LineGate extends InputStream {
    private final InputStream in;
    private volatile boolean raw;

    LineGate(InputStream in) {
        this.in = in;
    }

    void openRaw() {
        raw = true;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        if (n < 0) {
            return -1;
        }
        return one[0] & 0xff;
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
            int one = in.read();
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
