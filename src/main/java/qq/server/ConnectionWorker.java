package qq.server;

import qq.protocol.Msg;
import qq.protocol.Wire;
import qq.server.db.Database;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.Socket;
import java.sql.SQLException;

final class ConnectionWorker implements Runnable {
    private final Socket socket;
    private final Router router;

    ConnectionWorker(Socket socket, Router router) {
        this.socket = socket;
        this.router = router;
    }

    @Override
    public void run() {
        Session session = null;
        try {
            LineGate gate = new LineGate(socket.getInputStream());
            BufferedReader reader = Wire.reader(gate);
            Msg first = Wire.read(reader);
            if (first == null) {
                return;
            }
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
