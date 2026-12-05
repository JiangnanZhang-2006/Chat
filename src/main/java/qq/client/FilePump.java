package qq.client;

import qq.protocol.Msg;
import qq.protocol.Wire;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class FilePump {
    private static final int BUFFER = 8192;

    private FilePump() {
    }

    public static void send(String host, String username, String transferId, File file, long length) {
        Socket socket = null;
        try {
            socket = open(host);
            OutputStream output = socket.getOutputStream();
            Wire.send(output, hello(username, transferId, "sender"));
            try (InputStream input = new FileInputStream(file)) {
                copyExact(input, output, length);
            }
        } catch (IOException ignored) {
            return;
        } finally {
            close(socket);
        }
    }

    public static void receive(String host, String username, String transferId, Path target, long length) {
        Socket socket = null;
        boolean created = false;
        boolean complete = false;
        try {
            socket = open(host);
            Wire.send(socket.getOutputStream(), hello(username, transferId, "receiver"));
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (InputStream input = socket.getInputStream();
                 OutputStream fileOut = Files.newOutputStream(
                         target,
                         StandardOpenOption.CREATE_NEW,
                         StandardOpenOption.WRITE)) {
                created = true;
                complete = copyExact(input, fileOut, length);
            }
            if (!complete) {
                Files.deleteIfExists(target);
            }
        } catch (IOException ignored) {
            if (created) {
                deleteQuiet(target);
            }
        } finally {
            close(socket);
        }
    }

    private static Msg hello(String username, String transferId, String role) {
        return Msg.of("file_hello")
                .put("username", username)
                .put("transferId", transferId)
                .put("role", role);
    }

    private static boolean copyExact(InputStream input, OutputStream output, long length) throws IOException {
        byte[] buffer = new byte[BUFFER];
        long left = length;
        while (left > 0) {
            int size = (int) Math.min(buffer.length, left);
            int read = input.read(buffer, 0, size);
            if (read < 0) {
                return false;
            }
            output.write(buffer, 0, read);
            left -= read;
        }
        output.flush();
        return true;
    }

    private static Socket open(String host) throws IOException {
        Socket socket = new Socket();
        socket.setTcpNoDelay(true);
        socket.connect(new InetSocketAddress(host, Wire.PORT));
        return socket;
    }

    private static void close(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            return;
        }
    }

    private static void deleteQuiet(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            return;
        }
    }
}
