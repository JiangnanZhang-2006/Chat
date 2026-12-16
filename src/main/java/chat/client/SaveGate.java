package chat.client;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SaveGate {
    private final ConcurrentHashMap<String, AtomicBoolean> flags = new ConcurrentHashMap<>();

    public AtomicBoolean open(String from) {
        AtomicBoolean created = new AtomicBoolean(true);
        AtomicBoolean previous = flags.put(from, created);
        if (previous != null) {
            previous.set(false);
        }
        return created;
    }

    public void invalidate(String from) {
        if (from == null || from.isEmpty()) {
            for (AtomicBoolean flag : flags.values()) {
                flag.set(false);
            }
            flags.clear();
            return;
        }
        AtomicBoolean flag = flags.remove(from);
        if (flag != null) {
            flag.set(false);
        }
    }
}
