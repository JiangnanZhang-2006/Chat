package chat.server;

import chat.launch.LocalState;
import chat.server.db.Database;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.HexFormat;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

public final class LocalServer {
    private LocalServer() {
    }

    public static void main(String[] args) throws IOException, SQLException {
        Path directory = Path.of(args[0]);
        Path ready = directory.resolve(LocalState.READY_FILE);
        Path stop = directory.resolve("server.stop");
        try (FileChannel channel = FileChannel.open(directory.resolve("server.lock"), CREATE, WRITE);
             var lock = channel.tryLock()) {
            if (lock == null) {
                return;
            }
            Files.deleteIfExists(ready);
            Files.deleteIfExists(stop);
            Database database = Database.offline(directory);
            database.initSchema();
            database.recoverInterruptedTransfers();
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String token = HexFormat.of().formatHex(random);
            try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName(LocalState.LOOPBACK))) {
                Path pending = directory.resolve("server.pending");
                String status = server.getLocalPort() + "\n" + token + "\n";
                Files.writeString(pending, status);
                Files.move(pending, ready, REPLACE_EXISTING, ATOMIC_MOVE);
                ServerMain.serve(server, database, token, () -> stopRequested(stop, status));
            } finally {
                Files.deleteIfExists(ready);
                Files.deleteIfExists(stop);
            }
        }
    }

    private static boolean stopRequested(Path stop, String status) {
        try {
            return Files.exists(stop) && Files.readString(stop).equals(status);
        } catch (IOException ex) {
            return false;
        }
    }
}
