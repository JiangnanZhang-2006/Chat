package chat.server;

import chat.protocol.Wire;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

final class Transfer {
    private static final int BUFFER_SIZE = 8192;
    private static final int TIMEOUT_SECONDS = 30;
    private enum Result { DONE, FAILED, SENDER_LEFT, JOIN_TIMEOUT }

    private final String id;
    private final String messageId;
    private final String senderName;
    private final String receiverName;
    private final long length;
    private final FileHub hub;
    private Socket senderSocket;
    private Socket receiverSocket;
    private InputStream senderIn;
    private InputStream confirmation;
    private ScheduledFuture<?> timeout;
    private boolean ended;

    Transfer(String id, String messageId, String senderName, String receiverName, long length, FileHub hub) {
        this.id = id;
        this.messageId = messageId;
        this.senderName = senderName;
        this.receiverName = receiverName;
        this.length = length;
        this.hub = hub;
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

    synchronized void scheduleTimeout(ScheduledExecutorService scheduler) {
        if (!ended) {
            timeout = scheduler.schedule(() -> finish(Result.JOIN_TIMEOUT), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    void join(String role, String username, Socket socket, InputStream input, boolean confirmSave) {
        try {
            if (attach(role, username, socket, input, confirmSave)) {
                finish(pump() ? Result.DONE : Result.FAILED);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            abortBecause(username);
        } catch (IOException ex) {
            finish(Result.FAILED);
        }
    }

    private synchronized boolean attach(String role, String username, Socket socket, InputStream input,
                                        boolean confirmSave) throws InterruptedException {
        if (ended) {
            return false;
        }
        if ("sender".equals(role) && senderName.equals(username) && senderSocket == null) {
            senderSocket = socket;
            senderIn = input;
        } else if ("receiver".equals(role) && receiverName.equals(username) && receiverSocket == null) {
            receiverSocket = socket;
            confirmation = confirmSave ? input : null;
        } else {
            return false;
        }

        // The second connection relays the bytes. Leave the first one open and let TCP
        // buffer the upload until then, even if the sender already finished writing.
        if (senderSocket != null && receiverSocket != null) {
            timeout.cancel(false);
            return true;
        }
        while (!ended) {
            wait();
        }
        return false;
    }

    void abortBecause(String username) {
        finish(senderName.equals(username) ? Result.SENDER_LEFT : Result.FAILED);
    }

    private boolean pump() throws IOException {
        senderSocket.setSoTimeout(TIMEOUT_SECONDS * 1000);
        OutputStream out = receiverSocket.getOutputStream();
        byte[] buffer = new byte[BUFFER_SIZE];
        long remaining = length;
        while (remaining > 0) {
            int count = senderIn.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count <= 0) {
                return false;
            }
            out.write(buffer, 0, count);
            remaining -= count;
        }
        out.flush();
        // Older clients close immediately after receiving the last byte.
        if (confirmation == null) {
            return true;
        }
        receiverSocket.setSoTimeout(TIMEOUT_SECONDS * 1000);
        return confirmation.read() == Wire.FILE_SAVED;
    }

    private void finish(Result result) {
        synchronized (this) {
            if (ended || (result == Result.JOIN_TIMEOUT && senderSocket != null && receiverSocket != null)) {
                return;
            }
            ended = true;
            if (timeout != null) {
                timeout.cancel(false);
            }
            notifyAll();
        }
        if (senderSocket != null) {
            ConnectionWorker.closeSocket(senderSocket);
        }
        if (receiverSocket != null) {
            ConnectionWorker.closeSocket(receiverSocket);
        }
        hub.unregister(this);
        hub.note(messageId, senderName, receiverName, result == Result.DONE, result != Result.SENDER_LEFT);
    }
}
