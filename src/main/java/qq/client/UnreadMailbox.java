package qq.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class UnreadMailbox {
    private final Map<String, List<String>> lines = new HashMap<>();

    public synchronized int add(String username, String line) {
        List<String> bucket = lines.computeIfAbsent(username, key -> new ArrayList<>());
        bucket.add(line);
        return bucket.size();
    }

    public synchronized int count(String username) {
        List<String> bucket = lines.get(username);
        if (bucket == null) {
            return 0;
        }
        return bucket.size();
    }

    public synchronized List<String> drain(String username) {
        List<String> bucket = lines.remove(username);
        if (bucket == null) {
            return List.of();
        }
        return List.copyOf(bucket);
    }

    public synchronized Map<String, Integer> counts() {
        Map<String, Integer> copy = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : lines.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().size());
        }
        return copy;
    }
}
