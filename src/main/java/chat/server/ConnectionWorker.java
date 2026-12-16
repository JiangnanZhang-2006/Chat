package chat.server;

import chat.protocol.Msg;
import chat.protocol.Wire;
import chat.server.db.Database;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;

final class ConnectionWorker implements Runnable {
    private final Socket socket;
    private final Router router;

    private final String localToken;

    ConnectionWorker(Socket socket, Router router, String localToken) {
        this.socket = socket;
        this.router = router;
        this.localToken = localToken;
    }

    @Override
    public void run() {
        Session session = null;
        try {
            socket.setSoTimeout(10000);
            LineGate gate = new LineGate(socket.getInputStream());
            BufferedReader reader = Wire.reader(gate);
            Msg first = Wire.read(reader);
            if (localToken != null) {
                if (first == null || !"local_auth".equals(first.type()) || !MessageDigest.isEqual(
                        localToken.getBytes(StandardCharsets.US_ASCII),
                        first.str("token").getBytes(StandardCharsets.UTF_8))) {
                    return;
                }
                Wire.send(socket.getOutputStream(), Msg.of("local_ready"));
                first = Wire.read(reader);
            }
            if (first == null) {
                return;
            }
            if ("server_probe".equals(first.type())) {
                Wire.send(socket.getOutputStream(), Msg.of("server_ready"));
                return;
            }
            socket.setSoTimeout(0);
            if ("file_hello".equals(first.type())) {
                gate.openRaw();
                router.handleFile(socket, gate, first);
                return;
            }
            gate.openRaw();
            session = new Session(socket, socket.getOutputStream(), router.scheduler());
            router.handle(session, first);
            while (true) {
                Msg msg = Wire.read(reader);
                if (msg == null) {
                    break;
                }
                router.handle(session, msg);
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        } catch (IOException ex) {
            return;
        } catch (IllegalArgumentException ex) {
            return;
        } finally {
            if (session != null) {
                router.disconnect(session);
            }
            closeSocket();
        }
    }

    private void closeSocket() {
        try {
            socket.close();
        } catch (IOException ex) {
            return;
        }
    }
}
