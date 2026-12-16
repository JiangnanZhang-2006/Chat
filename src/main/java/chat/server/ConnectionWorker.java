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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

final class ConnectionWorker implements Runnable {
    private final Socket socket;
    private final Router router;

    private final String localToken;
    private final ScheduledExecutorService loginTimeouts;

    ConnectionWorker(Socket socket, Router router, String localToken, ScheduledExecutorService loginTimeouts) {
        this.socket = socket;
        this.router = router;
        this.localToken = localToken;
        this.loginTimeouts = loginTimeouts;
    }

    @Override
    public void run() {
        Session session = null;
        ScheduledFuture<?> loginDeadline = null;
        try {
            if (localToken == null) {
                loginDeadline = loginTimeouts.schedule(() -> closeSocket(socket), 30, TimeUnit.SECONDS);
            }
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
                if (loginDeadline != null) {
                    loginDeadline.cancel(false);
                    loginDeadline = null;
                }
                gate.openRaw();
                router.handleFile(socket, gate, first);
                return;
            }
            session = new Session(socket, socket.getOutputStream(), router.scheduler());
            for (Msg msg = first; msg != null; msg = Wire.read(reader)) {
                router.handle(session, msg);
                if (loginDeadline != null && session.username() != null) {
                    loginDeadline.cancel(false);
                    loginDeadline = null;
                }
            }
        } catch (SQLException ex) {
            System.err.println(Database.errorLine(ex));
        } catch (IOException ex) {
            return;
        } catch (IllegalArgumentException ex) {
            return;
        } finally {
            if (loginDeadline != null) {
                loginDeadline.cancel(false);
            }
            closeSocket(socket);
            if (session != null) {
                router.disconnect(session);
            }
        }
    }

    static void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ex) {
            return;
        }
    }
}
