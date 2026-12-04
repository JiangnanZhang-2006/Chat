package qq.client;

import qq.protocol.ChatRecord;
import qq.protocol.FriendView;
import qq.protocol.SessionView;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public interface ClientListener {
    boolean isChatOpen(String username);

    void onRegisterOk();

    void onFailed(String message);

    void onSnapshot(boolean login, String selfName, String color, List<FriendView> friends, List<FriendView> requests,
                    List<FriendView> outgoing, List<SessionView> sessions);

    void onHistory(String username, List<ChatRecord> messages);

    void onChatAck(String id, long time);

    void onChatFail(String id);

    void onIncomingText(String id, String from, String text, long time);

    void onRead(List<String> ids);

    void onPresence(String username, boolean online);

    void onFriendRequest(String from, String color, boolean online, ChatRecord card);

    void onFriendAccepted(String username, String color, boolean online, ChatRecord card);

    void onFriendRejected(String username, String color, ChatRecord card);

    void onAddFriend(boolean ok, String username, String color, boolean online, boolean friend, String message);

    void onAccept(boolean ok, String username, String color, boolean online, String message, ChatRecord card);

    void onReject(boolean ok, String username, String color, String message, ChatRecord card);

    void onFileStatus(String id, String status, long time);

    void onFileIncoming(String id, String from, String filename, long length, long time, AtomicBoolean valid);

    void onFileCancel(String from);

    void onFileResult(String id, String message);

    void onOutgoingReady(String peer);

    void onDisconnected();
}
