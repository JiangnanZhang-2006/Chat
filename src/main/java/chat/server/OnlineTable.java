package chat.server;

import chat.protocol.Msg;
import chat.protocol.Wire;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

final class OnlineTable {
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    Session get(String username) {
        if (username == null) {
            return null;
        }
        return sessions.get(username);
    }

    boolean isOnline(String username) {
        return username != null && sessions.containsKey(username);
    }

    Session replace(String username, Session session) {
        return sessions.put(username, session);
    }

    boolean removeIfSame(String username, Session session) {
        return sessions.remove(username, session);
    }

    void send(String username, Msg msg) {
        Session session = get(username);
        if (session == null) {
            return;
        }
        try {
            Wire.send(session.out(), msg);
        } catch (IOException ex) {
            session.closeSocket();
        }
    }
}
