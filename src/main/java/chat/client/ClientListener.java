package chat.client;

import chat.protocol.Avatar;
import chat.protocol.ChatRecord;
import chat.protocol.GroupLine;
import chat.protocol.GroupView;
import chat.protocol.HistoryPage;
import chat.protocol.PersonView;
import chat.protocol.Quote;
import chat.protocol.SessionView;

import java.util.List;

public interface ClientListener {
    boolean isChatOpen(String username);

    void onRegisterOk();

    void onFailed(String message);

    void onSnapshot(boolean login, String selfName, String color, Avatar avatar, List<PersonView> friends,
                    List<PersonView> requests, List<PersonView> outgoing, List<SessionView> sessions,
                    List<GroupView> groups);

    void onGroup(GroupView group);

    void onGroupGone(String groupId);

    void onGroupLines(String groupId, List<GroupLine> lines, boolean history);

    void onGroupReceipt(String groupId, String messageId, int unread);

    void onGroupReaders(String messageId, List<String> read, List<String> unread);

    void onGroupDing(String messageId, int count);

    void onDirectCard(ChatRecord card);

    void onGroupFail(String message, String id);

    void onHistory(String username, List<ChatRecord> messages);

    void onHistoryPage(HistoryPage.Reply reply);

    void onChatAck(String id, long time);

    void onChatFail(String id);

    void onIncomingText(String id, String from, String text, long time, Quote quote, String pieces);

    void onRead(List<String> ids);

    void onPresence(String username, boolean online);

    void onFriendRequest(String from, String color, boolean online, ChatRecord card);

    void onFriendAccepted(String username, String color, boolean online, ChatRecord card);

    void onFriendRejected(String username, String color, ChatRecord card);

    void onLookup(String query, String status, String username, String color, Avatar avatar);

    void onAddFriend(boolean ok, String username, String color, boolean online, boolean friend, String message);

    void onAccept(boolean ok, String username, String color, boolean online, String message, ChatRecord card);

    void onReject(boolean ok, String username, String color, String message, ChatRecord card);

    void onUnfriend(boolean ok, String username, String message);

    void onUnfriended(String username);

    void onHideResult(String id, boolean ok, String message);

    void onRecallResult(String id, boolean ok, String message, long time, String from, String to);

    void onRecalled(String id, String from, long time);

    void onQuoteGone(String id, String from, String to, String groupId);

    void onFileStatus(String id, String status, long time);

    void onFileIncoming(String id, String from, String filename, long length, long time, boolean replay, Quote quote);

    void onFileCancel(String id);

    void onFileResult(String id, String message);

    void onFileStates(String id, String filename, List<String> people, List<String> statuses);

    void onConnectionFailed();

    void onDisconnected();

    void onPasswordResult(boolean ok, String message);

    void onAvatarResult(boolean ok, String message, Avatar avatar);

    void onAvatar(String username, Avatar avatar);
}
