package qq.server;

import qq.protocol.Msg;
import qq.protocol.Wire;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class FileHub {
    private final OnlineTable online;
    private final ConcurrentHashMap<InviteKey, Invite> invites = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Transfer> transfers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<Transfer>> byUser = new ConcurrentHashMap<>();
    private volatile FileLog log = (messageId, from, to, status, alertSender, alert) -> {
    };

    FileHub(OnlineTable online) {
        this.online = online;
    }

    void setLog(FileLog log) {
        if (log != null) {
            this.log = log;
        }
    }

    void offer(Session session, String to, String filename, long length, String messageId, long time) {
        String from = session.username();
        String name = baseName(filename);
        Invite invite = new Invite(name, length, messageId, time);
        Invite previous = invites.put(new InviteKey(from, to), invite);
        if (previous != null) {
            log.onFileStatus(previous.messageId(), from, to, "cancelled", false, "");
        }
        Session target = online.get(to);
        if (target != null && invite.claimPrompt()) {
            try {
                Wire.send(target.out(), incoming(from, invite, false));
            } catch (IOException ex) {
                invite.releasePrompt();
                target.closeSocket();
            }
        }
    }

    void cancel(Session session, String to) {
        Invite invite = invites.remove(new InviteKey(session.username(), to));
        if (invite == null) {
            return;
        }
        log.onFileStatus(invite.messageId(), session.username(), to, "cancelled", false, "");
        online.send(to, Msg.of("file_cancel").put("from", session.username()));
    }

    void accept(Session session, String from) throws IOException {
        Invite invite = invites.remove(new InviteKey(from, session.username()));
        if (invite == null) {
            Wire.send(session.out(), Msg.of("file_result").put("message", "对方未接收"));
            return;
        }
        if (!online.isOnline(from)) {
            log.onFileStatus(invite.messageId(), from, session.username(), "sender_left", false, "");
            return;
        }
        String transferId = UUID.randomUUID().toString();
        Transfer transfer = new Transfer(transferId, invite.messageId(), from, session.username(), invite.length());
        register(transfer);
        log.onFileStatus(invite.messageId(), from, session.username(), "transferring", false, "");
        online.send(from, Msg.of("file_ready")
                .put("transferId", transferId)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("peer", session.username())
                .put("role", "sender"));
        Wire.send(session.out(), Msg.of("file_ready")
                .put("transferId", transferId)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("peer", from)
                .put("role", "receiver"));
    }

    void handleHello(Socket socket, InputStream input, Msg msg) {
        Transfer transfer = transfers.get(msg.str("transferId"));
        if (transfer == null) {
            return;
        }
        transfer.join(msg.str("role"), msg.str("username"), socket, input, online, this);
    }

    void onUserLeft(String username) {
        List<InviteKey> keys = new ArrayList<>(invites.keySet());
        for (InviteKey key : keys) {
            if (username.equals(key.from())) {
                Invite invite = invites.remove(key);
                if (invite != null) {
                    log.onFileStatus(invite.messageId(), key.from(), key.to(), "sender_left", false, "");
                    online.send(key.to(), Msg.of("file_cancel").put("from", username));
                }
            } else if (username.equals(key.to())) {
                Invite invite = invites.remove(key);
                if (invite != null) {
                    log.onFileStatus(invite.messageId(), key.from(), key.to(), "unreceived", true, "对方未接收");
                }
            }
        }
        Set<Transfer> mine = byUser.remove(username);
        if (mine == null) {
            return;
        }
        for (Transfer transfer : new ArrayList<>(mine)) {
            transfer.abortBecause(username, online, this);
        }
    }

    void replay(Session session) {
        String me = session.username();
        if (me == null || me.isEmpty()) {
            return;
        }
        for (var entry : invites.entrySet()) {
            InviteKey key = entry.getKey();
            if (!me.equals(key.to())) {
                continue;
            }
            Invite invite = entry.getValue();
            if (!invite.claimPrompt()) {
                continue;
            }
            try {
                Wire.send(session.out(), incoming(key.from(), invite, true));
            } catch (IOException ex) {
                invite.releasePrompt();
                session.closeSocket();
                return;
            }
        }
    }

    void note(String messageId, String from, String to, boolean ok, boolean alertSender) {
        String status = ok ? "done" : "failed";
        String alert = "";
        if (!ok && alertSender) {
            alert = "传输失败";
        }
        log.onFileStatus(messageId, from, to, status, !ok && alertSender, alert);
    }

    void unregister(Transfer transfer) {
        transfers.remove(transfer.id(), transfer);
        removeFrom(transfer.senderName(), transfer);
        removeFrom(transfer.receiverName(), transfer);
    }

    private void register(Transfer transfer) {
        transfers.put(transfer.id(), transfer);
        byUser.computeIfAbsent(transfer.senderName(), key -> ConcurrentHashMap.newKeySet()).add(transfer);
        byUser.computeIfAbsent(transfer.receiverName(), key -> ConcurrentHashMap.newKeySet()).add(transfer);
    }

    private void removeFrom(String username, Transfer transfer) {
        Set<Transfer> set = byUser.get(username);
        if (set != null) {
            set.remove(transfer);
        }
    }

    static String baseName(String filename) {
        int slash = filename.lastIndexOf('/');
        int back = filename.lastIndexOf('\\');
        int cut = Math.max(slash, back);
        if (cut < 0) {
            return filename;
        }
        return filename.substring(cut + 1);
    }

    private record InviteKey(String from, String to) {
    }

    private static Msg incoming(String from, Invite invite, boolean replay) {
        return Msg.of("file_incoming")
                .put("from", from)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("id", invite.messageId())
                .put("time", invite.time())
                .put("replay", replay);
    }

    private static final class Invite {
        private final String filename;
        private final long length;
        private final String messageId;
        private final long time;
        private boolean prompted;

        private Invite(String filename, long length, String messageId, long time) {
            this.filename = filename;
            this.length = length;
            this.messageId = messageId;
            this.time = time;
        }

        private String filename() {
            return filename;
        }

        private long length() {
            return length;
        }

        private String messageId() {
            return messageId;
        }

        private long time() {
            return time;
        }

        private synchronized boolean claimPrompt() {
            if (prompted) {
                return false;
            }
            prompted = true;
            return true;
        }

        private synchronized void releasePrompt() {
            prompted = false;
        }
    }

    interface FileLog {
        void onFileStatus(String messageId, String from, String to, String status, boolean alertSender, String alert);
    }
}
