package chat.server;

import java.util.concurrent.ConcurrentHashMap;

final class PendingIds {
    private final ConcurrentHashMap<String, String> held = new ConcurrentHashMap<>();

    void hold(String id, String username) {
        if (id == null || id.isEmpty() || username == null || username.isEmpty()) {
            return;
        }
        held.put(id, username);
    }

    boolean claim(String id, String username) {
        if (id == null || username == null) {
            return false;
        }
        return username.equals(held.remove(id));
    }
}
