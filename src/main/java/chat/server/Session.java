package chat.server;

import chat.protocol.Msg;
import chat.protocol.Wire;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class Session {
    private static final long PING_INTERVAL_MS = 30_000L;
    private static final long PING_WAIT_MS = 5_000L;

    private final Socket socket;
    private final OutputStream out;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object pingLock = new Object();
    private volatile boolean replaced;
    private volatile String username;
    private int pingGeneration;
    private boolean waitingPong;
    private int attempt;
    private long pingSentAt;
    private ScheduledFuture<?> pingFuture;

    Session(Socket socket, OutputStream out, ScheduledExecutorService scheduler) {
        this.socket = socket;
        this.out = out;
        this.scheduler = scheduler;
    }

    OutputStream out() {
        return out;
    }

    String username() {
        return username;
    }

    void setUsername(String username) {
        this.username = username;
    }

    boolean isReplaced() {
        return replaced;
    }

    void markReplaced() {
        replaced = true;
    }

    boolean markClosed() {
        return closed.compareAndSet(false, true);
    }

    void closeSocket() {
        try {
            socket.close();
        } catch (IOException ex) {
            return;
        }
    }

    void scheduleLoginPing() {
        final int generation;
        synchronized (pingLock) {
            pingGeneration++;
            generation = pingGeneration;
            waitingPong = false;
            attempt = 0;
            cancelFuture();
            pingFuture = scheduler.schedule(() -> sendPing(generation), PING_INTERVAL_MS, TimeUnit.MILLISECONDS);
        }
    }

    void onPong() {
        synchronized (pingLock) {
            if (!waitingPong || closed.get() || replaced) {
                return;
            }
            long sentAt = pingSentAt;
            int generation = pingGeneration;
            waitingPong = false;
            attempt = 0;
            cancelFuture();
            long delay = sentAt + PING_INTERVAL_MS - System.currentTimeMillis();
            if (delay < 0) {
                delay = 0;
            }
            pingFuture = scheduler.schedule(() -> sendPing(generation), delay, TimeUnit.MILLISECONDS);
        }
    }

    void cancelPing() {
        synchronized (pingLock) {
            pingGeneration++;
            waitingPong = false;
            attempt = 0;
            cancelFuture();
        }
    }

    private void sendPing(int generation) {
        synchronized (pingLock) {
            if (generation != pingGeneration || closed.get() || replaced || username == null) {
                return;
            }
            waitingPong = true;
            attempt = 1;
            pingSentAt = System.currentTimeMillis();
        }
        if (!writePing()) {
            return;
        }
        synchronized (pingLock) {
            if (generation != pingGeneration || !waitingPong || attempt != 1) {
                return;
            }
            pingFuture = scheduler.schedule(() -> pingTimeout(generation), PING_WAIT_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void pingTimeout(int generation) {
        boolean retry = false;
        boolean kill = false;
        synchronized (pingLock) {
            if (generation != pingGeneration || !waitingPong || closed.get() || replaced) {
                return;
            }
            if (attempt == 1) {
                attempt = 2;
                pingSentAt = System.currentTimeMillis();
                retry = true;
            } else {
                waitingPong = false;
                kill = true;
            }
        }
        if (kill) {
            closeSocket();
            return;
        }
        if (!retry || !writePing()) {
            return;
        }
        synchronized (pingLock) {
            if (generation != pingGeneration || !waitingPong || attempt != 2) {
                return;
            }
            pingFuture = scheduler.schedule(() -> pingTimeout(generation), PING_WAIT_MS, TimeUnit.MILLISECONDS);
        }
    }

    private boolean writePing() {
        try {
            Wire.send(out, Msg.of("ping"));
            return true;
        } catch (IOException ex) {
            closeSocket();
            return false;
        }
    }

    private void cancelFuture() {
        if (pingFuture != null) {
            pingFuture.cancel(false);
            pingFuture = null;
        }
    }
}
