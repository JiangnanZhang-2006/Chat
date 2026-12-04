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

    FileHub(OnlineTable online) {
        this.online = online;
    }

    void offer(Session session, String to, String filename, long length) throws IOException {
        String from = session.username();
        String name = baseName(filename);
        if (!online.isOnline(to)) {
            Wire.send(session.out(), Msg.of("file_result").put("message", "对方不在线"));
            return;
        }
        invites.put(new InviteKey(from, to), new Invite(name, length));
        online.send(to, Msg.of("file_incoming")
                .put("from", from)
                .put("filename", name)
                .put("length", length));
    }

    void cancel(Session session, String to) {
        Invite invite = invites.remove(new InviteKey(session.username(), to));
        if (invite == null) {
            return;
        }
        online.send(to, Msg.of("file_cancel").put("from", session.username()));
    }

    void accept(Session session, String from) throws IOException {
        Invite invite = invites.remove(new InviteKey(from, session.username()));
        if (invite == null) {
            Wire.send(session.out(), Msg.of("file_result").put("message", "对方未接收"));
            return;
        }
        if (!online.isOnline(from)) {
            Wire.send(session.out(), Msg.of("file_result").put("message", "对方不在线"));
            return;
        }
        String transferId = UUID.randomUUID().toString();
        Transfer transfer = new Transfer(transferId, from, session.username(), invite.length());
        register(transfer);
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
                if (invites.remove(key) != null) {
                    online.send(key.to(), Msg.of("file_cancel").put("from", username));
                }
            } else if (username.equals(key.to())) {
                if (invites.remove(key) != null) {
                    online.send(key.from(), Msg.of("file_result").put("message", "对方未接收"));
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

    private record Invite(String filename, long length) {
    }
}
