package chat.server;

import chat.protocol.Msg;
import chat.protocol.Quote;
import chat.protocol.Wire;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;

final class FileHub {
    private final OnlineTable online;
    private final ScheduledExecutorService scheduler;
    private final ConcurrentHashMap<InviteKey, Invite> invites = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Transfer> transfers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<Transfer>> byUser = new ConcurrentHashMap<>();
    private volatile FileLog log = (messageId, from, to, status, alertSender, alert) -> {
    };

    FileHub(OnlineTable online, ScheduledExecutorService scheduler) {
        this.online = online;
        this.scheduler = scheduler;
    }

    void setLog(FileLog log) {
        if (log != null) {
            this.log = log;
        }
    }

    void offer(Session session, String to, String filename, long length, String messageId, long time, String groupId) {
        offer(session, to, filename, length, messageId, time, groupId, Quote.NONE);
    }

    void offer(Session session, String to, String filename, long length, String messageId, long time, String groupId,
               Quote quote) {
        String from = session.username();
        String name = baseName(filename);
        String room = groupId == null ? "" : groupId;
        Invite invite = new Invite(name, length, messageId, time, from, room, quote);
        invites.put(new InviteKey(messageId, to), invite);
        if (!room.isEmpty()) {
            return;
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

    void stop(String messageId) {
        if (messageId == null || messageId.isEmpty()) {
            return;
        }
        for (InviteKey key : new ArrayList<>(invites.keySet())) {
            if (!messageId.equals(key.messageId())) {
                continue;
            }
            Invite invite = invites.get(key);
            if (invite == null) {
                continue;
            }
            if (invites.remove(key, invite)) {
                log.onFileStatus(messageId, invite.sender(), key.to(), "cancelled", false, "");
                online.send(key.to(), Msg.of("file_cancel").put("from", invite.sender()).put("id", messageId));
            }
        }
        for (Transfer transfer : new ArrayList<>(transfers.values())) {
            if (messageId.equals(transfer.messageId())) {
                transfer.abortBecause(transfer.senderName());
            }
        }
    }

    void cancel(Session session, String messageId) {
        if (messageId == null || messageId.isEmpty()) {
            return;
        }
        String me = session.username();
        for (InviteKey key : new ArrayList<>(invites.keySet())) {
            if (!messageId.equals(key.messageId())) {
                continue;
            }
            Invite invite = invites.get(key);
            if (invite == null || !me.equals(invite.sender())) {
                continue;
            }
            if (invites.remove(key, invite)) {
                log.onFileStatus(messageId, me, key.to(), "cancelled", false, "");
                online.send(key.to(), Msg.of("file_cancel").put("from", me).put("id", messageId));
            }
        }
    }

    void dropMember(String groupId, String username) {
        if (groupId == null || groupId.isEmpty() || username == null || username.isEmpty()) {
            return;
        }
        for (InviteKey key : new ArrayList<>(invites.keySet())) {
            Invite invite = invites.get(key);
            if (invite == null || !username.equals(key.to()) || !groupId.equals(invite.groupId())) {
                continue;
            }
            if (invites.remove(key, invite)) {
                log.onFileStatus(key.messageId(), invite.sender(), username, "unreceived", false, "");
            }
        }
    }

    void accept(Session session, String from, String messageId) throws IOException {
        InviteKey key = new InviteKey(messageId, session.username());
        Invite invite = invites.get(key);
        if (invite == null || !invite.sender().equals(from) || !invites.remove(key, invite)) {
            Wire.send(session.out(), Msg.of("file_result").put("id", messageId).put("message", "对方未接收"));
            return;
        }
        if (!online.isOnline(from)) {
            log.onFileStatus(invite.messageId(), from, session.username(), "sender_left", false, "");
            return;
        }
        String transferId = UUID.randomUUID().toString();
        Transfer transfer = new Transfer(transferId, invite.messageId(), from, session.username(), invite.length(), this);
        register(transfer);
        log.onFileStatus(invite.messageId(), from, session.username(), "transferring", false, "");
        transfer.scheduleTimeout(scheduler);
        online.send(from, Msg.of("file_ready")
                .put("transferId", transferId)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("id", invite.messageId())
                .put("peer", session.username())
                .put("role", "sender"));
        Wire.send(session.out(), Msg.of("file_ready")
                .put("transferId", transferId)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("id", invite.messageId())
                .put("peer", from)
                .put("role", "receiver"));
    }

    void handleHello(Socket socket, InputStream input, Msg msg) {
        Transfer transfer = transfers.get(msg.str("transferId"));
        if (transfer == null) {
            return;
        }
        transfer.join(msg.str("role"), msg.str("username"), socket, input, msg.bool("confirmSave"));
    }

    void onUserLeft(String username) {
        List<InviteKey> keys = new ArrayList<>(invites.keySet());
        for (InviteKey key : keys) {
            Invite invite = invites.get(key);
            if (invite == null) {
                continue;
            }
            if (username.equals(invite.sender())) {
                if (invites.remove(key, invite)) {
                    log.onFileStatus(key.messageId(), invite.sender(), key.to(), "sender_left", false, "");
                    online.send(key.to(), Msg.of("file_cancel").put("from", username).put("id", key.messageId()));
                }
            } else if (username.equals(key.to()) && invite.groupId().isEmpty()) {
                if (invites.remove(key, invite)) {
                    log.onFileStatus(key.messageId(), invite.sender(), key.to(), "unreceived", true, "对方未接收");
                }
            }
        }
        Set<Transfer> mine = byUser.remove(username);
        if (mine == null) {
            return;
        }
        for (Transfer transfer : new ArrayList<>(mine)) {
            transfer.abortBecause(username);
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
            if (!invite.groupId().isEmpty() || !invite.claimPrompt()) {
                continue;
            }
            try {
                Wire.send(session.out(), incoming(invite.sender(), invite, true));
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

    private record InviteKey(String messageId, String to) {
    }

    private static Msg incoming(String from, Invite invite, boolean replay) {
        return Msg.of("file_incoming")
                .put("from", from)
                .put("filename", invite.filename())
                .put("length", invite.length())
                .put("id", invite.messageId())
                .put("time", invite.time())
                .put("replay", replay)
                .putQuote(invite.quote(), "");
    }

    private static final class Invite {
        private final String filename;
        private final long length;
        private final String messageId;
        private final long time;
        private final String sender;
        private final String groupId;
        private final Quote quote;
        private boolean prompted;

        private Invite(String filename, long length, String messageId, long time, String sender, String groupId,
                       Quote quote) {
            this.filename = filename;
            this.length = length;
            this.messageId = messageId;
            this.time = time;
            this.sender = sender;
            this.groupId = groupId == null ? "" : groupId;
            this.quote = quote == null ? Quote.NONE : quote;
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

        private String sender() {
            return sender;
        }

        private String groupId() {
            return groupId;
        }

        private Quote quote() {
            return quote;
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
