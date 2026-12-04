package qq.client;

import qq.protocol.FriendView;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public interface ClientListener {
    boolean isChatOpen(String username);

    void onRegisterOk();

    void onLoginOk(List<FriendView> friends, List<String> requests, Map<String, Integer> unread);

    void onFailed(String message);

    void onFriendRequest(String from);

    void onFriendAccepted(String username, boolean online, String message);

    void onFriendRejected(String username, String message);

    void onPresence(String username, boolean online);

    void onRefresh(List<FriendView> friends, List<String> requests, Map<String, Integer> unread);

    void onChatLine(String username, String line);

    void onUnread(String username, int count);

    void onChatFailed(String username, String id, String message);

    void onAddFriendResult(String username, String message, boolean online);

    void onAcceptResult(boolean ok, String username, boolean online, String message);

    void onRejectResult(boolean ok, String username, String message);

    void onFileIncoming(String from, String filename, long length, AtomicBoolean valid);

    void onFileCancel(String from);

    void onFileResult(String message, List<String> stoppedPeers);

    void onOutgoingReady(String peer);

    void onDisconnected();
}
