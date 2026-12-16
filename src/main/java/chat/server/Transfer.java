package chat.server;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;

final class Transfer {
    private static final int BUFFER_SIZE = 8192;

    private final String id;
    private final String messageId;
    private final String senderName;
    private final String receiverName;
    private final long length;
    private final Object lock = new Object();
    private Socket senderSocket;
    private Socket receiverSocket;
    private InputStream senderIn;
    private boolean started;
    private boolean ended;
    private boolean silent;

    Transfer(String id, String messageId, String senderName, String receiverName, long length) {
        this.id = id;
        this.messageId = messageId;
        this.senderName = senderName;
        this.receiverName = receiverName;
        this.length = length;
    }

    String id() {
        return id;
    }

    String messageId() {
        return messageId;
    }

    String senderName() {
        return senderName;
    }

    String receiverName() {
        return receiverName;
    }

    void join(String role, String username, Socket socket, InputStream input, OnlineTable online, FileHub hub) {
        boolean senderRole = "sender".equals(role);
        boolean receiverRole = "receiver".equals(role);
        if (senderRole && !senderName.equals(username)) {
            return;
        }
        if (receiverRole && !receiverName.equals(username)) {
            return;
        }
        if (!senderRole && !receiverRole) {
            return;
        }
        boolean attached = false;
        synchronized (lock) {
            if (!ended) {
                if (senderRole && senderSocket == null) {
                    senderSocket = socket;
                    senderIn = input;
                    attached = true;
                } else if (receiverRole && receiverSocket == null) {
                    receiverSocket = socket;
                    attached = true;
                }
                if (attached && senderSocket != null && receiverSocket != null && !started) {
                    started = true;
                    lock.notifyAll();
                }
            }
        }
        if (!attached) {
            return;
        }
        if (senderRole) {
            runSender(online, hub);
        } else {
            watchReceiver(socket, input, online, hub);
        }
    }

    void abortBecause(String username, OnlineTable online, FileHub hub) {
        boolean notifySender;
        synchronized (lock) {
            if (ended) {
                return;
            }
            ended = true;
            notifySender = !senderName.equals(username);
            silent = !notifySender;
            lock.notifyAll();
        }
        closeSockets();
        hub.unregister(this);
        hub.note(messageId, senderName, receiverName, false, notifySender);
    }

    private void runSender(OnlineTable online, FileHub hub) {
        ByteArrayOutputStream stash = new ByteArrayOutputStream();
        try {
            senderSocket.setSoTimeout(500);
            byte[] buffer = new byte[BUFFER_SIZE];
            while (true) {
                boolean go;
                synchronized (lock) {
                    if (ended) {
                        return;
                    }
                    go = started;
                }
                if (go) {
                    break;
                }
                try {
                    int count = senderIn.read(buffer);
                    if (count < 0) {
                        finish(false, online, hub);
                        return;
                    }
                    stash.write(buffer, 0, count);
                } catch (SocketTimeoutException ex) {
                    continue;
                }
            }
            senderSocket.setSoTimeout(0);
        } catch (IOException ex) {
            synchronized (lock) {
                if (ended) {
                    return;
                }
            }
            finish(false, online, hub);
            return;
        }
        pump(online, hub, stash.toByteArray());
    }

    private void watchReceiver(Socket socket, InputStream input, OnlineTable online, FileHub hub) {
        try {
            socket.setSoTimeout(500);
            while (true) {
                synchronized (lock) {
                    if (ended) {
                        return;
                    }
                }
                try {
                    int value = input.read();
                    if (value < 0) {
                        finish(false, online, hub);
                        return;
                    }
                } catch (SocketTimeoutException ex) {
                    continue;
                } catch (IOException ex) {
                    finish(false, online, hub);
                    return;
                }
            }
        } catch (IOException ex) {
            finish(false, online, hub);
        } finally {
            try {
                socket.setSoTimeout(0);
            } catch (IOException ex) {
                return;
            }
        }
    }

    private void pump(OnlineTable online, FileHub hub, byte[] prefix) {
        InputStream in;
        Socket destination;
        synchronized (lock) {
            in = senderIn;
            destination = receiverSocket;
        }
        if (in == null || destination == null) {
            finish(false, online, hub);
            return;
        }
        in = new SequenceInputStream(new ByteArrayInputStream(prefix), in);
        boolean ok = false;
        try {
            OutputStream out = destination.getOutputStream();
            byte[] buffer = new byte[BUFFER_SIZE];
            long remaining = length;
            while (remaining > 0) {
                int want = (int) Math.min(buffer.length, remaining);
                int count = in.read(buffer, 0, want);
                if (count <= 0) {
                    break;
                }
                out.write(buffer, 0, count);
                remaining -= count;
            }
            if (remaining == 0) {
                out.flush();
                ok = true;
            }
        } catch (IOException ex) {
            ok = false;
        }
        finish(ok, online, hub);
    }

    private void finish(boolean ok, OnlineTable online, FileHub hub) {
        boolean report;
        synchronized (lock) {
            if (ended) {
                return;
            }
            ended = true;
            report = !ok && !silent;
            lock.notifyAll();
        }
        closeSockets();
        hub.unregister(this);
        hub.note(messageId, senderName, receiverName, ok, report);
    }

    private void closeSockets() {
        Socket left;
        Socket right;
        synchronized (lock) {
            left = senderSocket;
            right = receiverSocket;
        }
        close(left);
        close(right);
    }

    private static void close(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ex) {
            return;
        }
    }
}
