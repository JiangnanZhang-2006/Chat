package chat.server;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;

final class AuthenticationLimits {
    private static final long MINUTE = Duration.ofMinutes(1).toNanos();
    private final Semaphore concurrent = new Semaphore(4);
    private final Map<String, Window> operations = Map.of(
            "login", new Window(20, Duration.ofSeconds(1).toNanos()),
            "register", new Window(10, MINUTE),
            "password", new Window(20, MINUTE));
    private final Map<String, Window> accounts = new HashMap<>();
    private long nextCleanup = System.nanoTime();

    synchronized boolean tryStart(String operation) {
        if (!concurrent.tryAcquire()) {
            return false;
        }
        if (operations.get(operation).allow(System.nanoTime())) {
            return true;
        }
        concurrent.release();
        return false;
    }

    void finish() {
        concurrent.release();
    }

    synchronized boolean allowAccount(String canonicalUsername) {
        long now = System.nanoTime();
        if (now - nextCleanup >= 0) {
            accounts.values().removeIf(window -> window.expired(now));
            nextCleanup = now + MINUTE;
        }
        return accounts.computeIfAbsent(canonicalUsername, ignored -> new Window(5, MINUTE)).allow(now);
    }

    synchronized void resetAccount(String canonicalUsername) {
        accounts.remove(canonicalUsername);
    }

    private static final class Window {
        private final int limit;
        private final long duration;
        private final ArrayDeque<Long> attempts = new ArrayDeque<>();

        private Window(int limit, long duration) {
            this.limit = limit;
            this.duration = duration;
        }

        boolean expired(long now) {
            return attempts.isEmpty() || now - attempts.getLast() >= duration;
        }

        boolean allow(long now) {
            while (!attempts.isEmpty() && now - attempts.getFirst() >= duration) {
                attempts.removeFirst();
            }
            if (attempts.size() >= limit) {
                return false;
            }
            attempts.addLast(now);
            return true;
        }
    }
}
