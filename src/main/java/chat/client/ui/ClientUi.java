package chat.client.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import chat.client.ClientListener;
import chat.client.ClientSession;
import chat.client.Endpoint;
import chat.client.OfflineService;

import chat.protocol.Avatar;
import chat.protocol.ChatRecord;
import chat.protocol.ChatTexts;
import chat.protocol.GroupLine;
import chat.protocol.GroupView;
import chat.protocol.HistoryPage;
import chat.protocol.PersonView;
import chat.protocol.Quote;
import chat.protocol.SessionView;

import javax.net.ssl.SSLException;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

public final class ClientUi implements ClientListener, ShellActions {
    private static final String ADDRESS_KEY = "onlineAddress";
    private static final Preferences CONNECTION_PREFS = Preferences.userNodeForPackage(ClientUi.class).node("connection");

    private final Stage homeStage;
    private final String defaultAddress = System.getProperty("chat.online.endpoint", "frp-shy.com:57439").strip();
    private final PauseTransition authTimeout = new PauseTransition(Duration.seconds(12));
    private final Map<String, SaveDirectoryPrompt> savePrompts = new HashMap<>();
    private ClientSession session;
    private AuthView authView;
    private String onlineAddress;
    private Endpoint authEndpoint;
    private boolean offline;
    private long connectionAttempt;
    private MainView mainView;
    private Stage mainStage;
    private AddFriendWindow addWindow;
    private CreateGroupWindow createWindow;
    private InviteGroupWindow inviteWindow;
    private ReadersWindow readersWindow;
    private FileStatesWindow fileStatesWindow;
    private boolean pendingCreate;
    private String pendingJoin = "";
    private String inviteGroupId = "";
    private String lookupQuery = "";
    private String lookupUser = "";
    private Avatar lookupAvatar = Avatar.NONE;
    private boolean leaving;

    public ClientUi(Stage homeStage) {
        this.homeStage = homeStage;
        this.session = new ClientSession(this);
    }

    public void open() {
        onlineAddress = CONNECTION_PREFS.get(ADDRESS_KEY, defaultAddress);
        authView = new AuthView(onlineAddress, this::submitAuth, this::switchMode,
                () -> startOffline(""), () -> testAddress(authView.address()), this::restoreAddress);
        var scene = Styles.scene(authView.root(), 492, 600);
        scene.getStylesheets().add(ClientUi.class.getResource("/auth.css").toExternalForm());
        homeStage.setTitle("Chat");
        homeStage.setScene(scene);
        homeStage.setMinWidth(382);
        homeStage.setMinHeight(446);
        homeStage.setOnCloseRequest(this::closeHome);
        authTimeout.setOnFinished(event -> {
            resetAuthSession();
            authView.showFormNotice("请求超时，请重试。", true);
        });
        homeStage.show();
        startOnline();
        Platform.runLater(authView::focusForm);
    }

    private void switchMode() {
        if (offline) {
            startOnline();
        } else {
            startOffline("");
        }
    }

    private void startOnline() {
        resetAuthSession();
        offline = false;
        authEndpoint = null;
        authView.showConnection(false, true, false, "");

        String targetAddress = onlineAddress;
        Endpoint endpoint;
        try {
            endpoint = Endpoint.online(targetAddress);
        } catch (IllegalArgumentException ex) {
            startOffline("云端地址未配置或格式有误");
            return;
        }
        probe(endpoint, failure -> {
            if (failure.isEmpty()) {
                useOnline(targetAddress, endpoint);
            } else {
                startOffline(failure);
            }
        });
    }

    private void startOffline(String notice) {
        boolean changedMode = !offline;
        resetAuthSession();
        offline = true;
        authEndpoint = null;
        long attempt = ++connectionAttempt;
        String initialNotice = notice.isEmpty() ? "" : notice + "。";
        authView.showConnection(true, true, false, initialNotice);
        Thread.startVirtualThread(() -> {
            try {
                Endpoint endpoint = OfflineService.connect();
                ifCurrent(attempt, () -> {
                    authEndpoint = endpoint;
                    String switched = changedMode && !notice.isEmpty()
                            ? notice + "，已切换到本地。" : initialNotice;
                    authView.showConnection(true, false, true, switched);
                });
            } catch (IOException ex) {
                ifCurrent(attempt, () -> authView.showConnection(true, false, false, ex.getMessage()));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void restoreAddress() {
        authView.setAddress(defaultAddress);
        testAddress(defaultAddress);
    }

    private void testAddress(String address) {
        Endpoint candidate;
        try {
            candidate = Endpoint.online(address);
        } catch (IllegalArgumentException ex) {
            authView.showAddressNotice(address.isBlank() ? "请填写服务器地址。"
                    : "地址格式有误，请输入域名或 IP，可附端口。", true);
            return;
        }

        authView.setTestingAddress(true);
        authView.showAddressNotice("", false);
        probe(candidate, failure -> {
            authView.setTestingAddress(false);
            if (!failure.isEmpty()) {
                authView.showAddressNotice(failure + "，请检查地址与端口。", true);
                return;
            }
            if (offline || !candidate.equals(authEndpoint)) {
                resetAuthSession();
            }
            useOnline(address, candidate);
            authView.showAddressNotice("连接成功，已使用此地址。", false);
        });
    }

    private void useOnline(String address, Endpoint endpoint) {
        onlineAddress = address;
        offline = false;
        authEndpoint = endpoint;
        if (!address.equals(CONNECTION_PREFS.get(ADDRESS_KEY, ""))) {
            CONNECTION_PREFS.put(ADDRESS_KEY, address);
            try {
                CONNECTION_PREFS.flush();
            } catch (BackingStoreException ignored) {
                // The current connection can still be used if preferences cannot be persisted.
            }
        }
        authView.showConnection(false, false, true, "");
    }

    private void probe(Endpoint candidate, Consumer<String> onResult) {
        long attempt = ++connectionAttempt;
        PauseTransition timeout = new PauseTransition(Duration.seconds(10));
        timeout.setOnFinished(event -> {
            if (!leaving && attempt == connectionAttempt) {
                connectionAttempt++;
                onResult.accept("云端连接超时");
            }
        });
        timeout.play();
        Thread.startVirtualThread(() -> {
            String failure = "";
            try {
                candidate.probe();
            } catch (IOException ex) {
                failure = "云端连接失败";
                for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                    if (cause instanceof SSLException) {
                        failure = "服务器的 TLS 连接校验失败";
                        break;
                    }
                }
            }
            String result = failure;
            ifCurrent(attempt, () -> {
                timeout.stop();
                onResult.accept(result);
            });
        });
    }

    private void submitAuth() {
        if (authEndpoint == null || !authView.canSubmit()) {
            return;
        }
        if (authView.username().isEmpty()) {
            authView.showFormNotice("请输入用户名。", true);
            authView.focusForm();
            return;
        }
        authView.showFormNotice("", false);
        authView.setSubmitting(true);
        authTimeout.playFromStart();
        if (authView.registering()) {
            session.register(authEndpoint, authView.username(), authView.password());
        } else {
            session.login(authEndpoint, authView.username(), authView.password());
        }
    }

    private void resetAuthSession() {
        session.close();
        session = new ClientSession(this);
        authTimeout.stop();
        authView.clearPassword();
        authView.setSubmitting(false);
        authView.showFormNotice("", false);
    }

    private void ifCurrent(long attempt, Runnable action) {
        Platform.runLater(() -> {
            if (!leaving && attempt == connectionAttempt) {
                action.run();
            }
        });
    }

    @Override
    public boolean isChatOpen(String username) {
        return mainView != null && username != null && username.equals(mainView.selected()) && mainView.showingLatest();
    }

    @Override
    public void onRegisterOk() {
        authTimeout.stop();
        authView.setSubmitting(false);
        authView.showRegistration(false);
        authView.showFormNotice("账号已创建，请登录。", false);
    }

    @Override
    public void onFailed(String message) {
        if (mainView == null) {
            authTimeout.stop();
            authView.setSubmitting(false);
            authView.showFormNotice(message, true);
        } else {
            Alerts.show(message);
        }
    }

    @Override
    public void onSnapshot(boolean login, String selfName, String color, Avatar avatar, List<PersonView> friends,
                           List<PersonView> requests, List<PersonView> outgoing, List<SessionView> sessions,
                           List<GroupView> groups) {
        if (login) {
            ensureMain(selfName, color);
            mainView.apply(color, avatar, friends, requests, outgoing, sessions);
            mainView.applyGroups(groups);
            authTimeout.stop();
            authView.clearPassword();
            authView.setSubmitting(false);
            mainStage.show();
            mainStage.toFront();
            homeStage.hide();
            return;
        }
        if (mainView != null) {
            mainView.apply(color, avatar, friends, requests, outgoing, sessions);
            mainView.applyGroups(groups);
        }
    }

    @Override
    public void onGroup(GroupView group) {
        if (mainView == null || group == null) {
            return;
        }
        boolean fresh = mainView.putGroup(group);
        if (pendingCreate && fresh) {
            pendingCreate = false;
            mainView.openGroup(group.id());
            return;
        }
        if (group.id().equals(pendingJoin)) {
            pendingJoin = "";
            mainView.openGroup(group.id());
        }
    }

    @Override
    public void onGroupGone(String groupId) {
        if (mainView != null) {
            mainView.dropGroup(groupId);
        }
    }

    @Override
    public void onGroupLines(String groupId, List<GroupLine> lines, boolean history) {
        if (mainView == null) {
            return;
        }
        mainView.deliverForward(lines);
        if (history) {
            mainView.showGroupHistory(groupId, lines);
            return;
        }
        mainView.appendGroupLines(groupId, lines);
    }

    @Override
    public void onGroupReceipt(String groupId, String messageId, int unread) {
        if (mainView != null) {
            mainView.groupReceipt(groupId, messageId, unread);
        }
    }

    @Override
    public void onGroupReaders(String messageId, List<String> read, List<String> unread) {
        if (mainStage == null || mainView == null) {
            return;
        }
        if (readersWindow == null) {
            readersWindow = new ReadersWindow(mainStage);
        }
        readersWindow.show(messageId, read, unread, !mainView.groupDisbanded(mainView.openGroupId()), () -> session.ding(messageId));
    }

    @Override
    public void onGroupDing(String messageId, int count) {
        if (readersWindow != null) {
            readersWindow.reminded(messageId, count);
        }
    }

    @Override
    public void onDirectCard(ChatRecord card) {
        if (mainView == null || card == null) {
            return;
        }
        if ("group_reply".equals(card.kind())) {
            String status = ChatTexts.ACCEPTED.equals(card.body()) ? "accepted" : "rejected";
            mainView.noteGroupCard(card.filename(), status);
        }
        if (session.selfName().equals(card.from())) {
            mainView.appendLocal(card);
            return;
        }
        mainView.incoming(card);
    }

    @Override
    public void onGroupFail(String message, String id) {
        pendingCreate = false;
        pendingJoin = "";
        if (readersWindow != null) {
            readersWindow.dingFailed();
        }
        Alerts.show(message);
        if (mainView != null) {
            mainView.failForward(id);
        }
    }

    @Override
    public void onHistory(String username, List<ChatRecord> messages) {
        if (mainView == null || !username.equals(mainView.selected())) {
            return;
        }
        mainView.showHistory(username, messages);
    }

    @Override
    public void onHistoryPage(HistoryPage.Reply reply) {
        if (mainView != null) {
            mainView.showHistoryPage(reply);
        }
    }

    @Override
    public void onChatAck(String id, long time) {
        if (mainView != null) {
            mainView.ack(id, time);
        }
    }

    @Override
    public void onChatFail(String id) {
        if (mainView != null) {
            mainView.fail(id);
        }
    }

    @Override
    public void onIncomingText(String id, String from, String text, long time, Quote quote, String pieces) {
        if (mainView == null) {
            return;
        }
        mainView.incoming(new ChatRecord(id, from, session.selfName(), time, "text", text, "", 0L, "", false, quote, pieces));
    }

    @Override
    public void onRead(List<String> ids) {
        if (mainView != null) {
            mainView.markRead(ids);
        }
    }

    @Override
    public void onPresence(String username, boolean online) {
        if (mainView != null) {
            mainView.setOnline(username, online);
        }
    }

    @Override
    public void onFriendRequest(String from, String color, boolean online, ChatRecord card) {
        if (mainView == null) {
            return;
        }
        mainView.noteIncoming(from, color, online);
        if (card != null) {
            mainView.incoming(card);
        }
    }

    @Override
    public void onFriendAccepted(String username, String color, boolean online, ChatRecord card) {
        if (mainView == null) {
            return;
        }
        mainView.noteRelation(username, color, online, true);
        if (card != null) {
            mainView.incoming(card);
        }
    }

    @Override
    public void onFriendRejected(String username, String color, ChatRecord card) {
        if (mainView == null) {
            return;
        }
        mainView.clearIncoming(username);
        if (card != null) {
            mainView.incoming(card);
        }
    }

    @Override
    public void onLookup(String query, String status, String username, String color, Avatar avatar) {
        if (addWindow == null || !addWindow.isShowing() || !query.equals(lookupQuery)) {
            return;
        }
        boolean person = "none".equals(status) || "incoming".equals(status)
                || "friend".equals(status) || "outgoing".equals(status);
        lookupUser = person ? username : "";
        lookupAvatar = person && avatar != null ? avatar : Avatar.NONE;
        addWindow.showLookup(status, username, color, avatar);
    }

    @Override
    public void onAddFriend(boolean ok, String username, String color, boolean online, boolean friend, String message) {
        if (!ok) {
            if (addWindow != null && addWindow.isShowing()) {
                addWindow.showFailure(message);
            }
            return;
        }
        if (addWindow != null) {
            addWindow.close();
        }
        if (mainView == null) {
            return;
        }
        mainView.noteRelation(username, color, online, friend);
        if (username.equals(lookupUser) && lookupAvatar.present()) {
            mainView.setPersonAvatar(username, lookupAvatar);
        }
        mainView.openPerson(username);
    }

    @Override
    public void onAccept(boolean ok, String username, String color, boolean online, String message, ChatRecord card) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView == null) {
            return;
        }
        mainView.noteRelation(username, color, online, true);
        if (card != null) {
            mainView.appendLocal(card);
        }
    }

    @Override
    public void onReject(boolean ok, String username, String color, String message, ChatRecord card) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView == null) {
            return;
        }
        mainView.clearIncoming(username);
        if (card != null) {
            mainView.appendLocal(card);
        }
    }

    @Override
    public void onUnfriend(boolean ok, String username, String message) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView != null) {
            mainView.dropFriend(username);
        }
    }

    @Override
    public void onUnfriended(String username) {
        if (mainView != null) {
            mainView.dropFriend(username);
        }
    }

    @Override
    public void onHideResult(String id, boolean ok, String message) {
        if (mainView != null) {
            mainView.hideResult(id, ok, message);
        }
    }

    @Override
    public void onRecallResult(String id, boolean ok, String message, long time, String from, String to) {
        if (mainView != null) {
            mainView.recallResult(id, ok, message, time, from, to);
        }
    }

    @Override
    public void onRecalled(String id, String from, long time) {
        if (mainView != null) {
            mainView.recalled(id, from, time);
        }
    }

    @Override
    public void onQuoteGone(String id, String from, String to, String groupId) {
        if (mainView != null) {
            mainView.quoteGone(id, from, to, groupId);
        }
    }

    @Override
    public void onFileStatus(String id, String status, long time) {
        if (mainView != null) {
            mainView.fileStatus(id, status, time);
        }
    }

    @Override
    public void onFileIncoming(String id, String from, String filename, long length, long time, boolean replay, Quote quote) {
        if (mainView == null || replay) {
            return;
        }
        long stamp = time > 0 ? time : System.currentTimeMillis();
        mainView.incoming(new ChatRecord(
                id, from, session.selfName(), stamp, "file", filename, filename, length, "waiting", false, quote, ""));
    }

    @Override
    public void receiveFile(String from, String filename, long length, String id) {
        if (from == null || from.isEmpty() || filename == null || filename.isEmpty() || id == null || id.isEmpty()) {
            return;
        }
        AtomicBoolean valid = session.openSave(id);
        SaveDirectoryPrompt previous = savePrompts.remove(id);
        if (previous != null) {
            previous.close();
        }
        SaveDirectoryPrompt prompt = new SaveDirectoryPrompt(filename, length, valid);
        savePrompts.put(id, prompt);
        File directory = prompt.choose(activeWindow());
        savePrompts.remove(id, prompt);
        if (directory == null || !valid.get()) {
            return;
        }
        session.acceptFile(from, directory, filename, id);
    }

    @Override
    public void onFileCancel(String id) {
        if (id == null || id.isEmpty()) {
            for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
                prompt.close();
            }
            savePrompts.clear();
            return;
        }
        SaveDirectoryPrompt prompt = savePrompts.remove(id);
        if (prompt != null) {
            prompt.close();
        }
    }

    @Override
    public void onFileStates(String id, String filename, List<String> people, List<String> statuses) {
        if (fileStatesWindow == null) {
            fileStatesWindow = new FileStatesWindow(mainStage);
        }
        fileStatesWindow.show(filename, people, statuses);
    }

    @Override
    public void onFileResult(String id, String message) {
        if ("未送达".equals(message)) {
            if (mainView != null) {
                mainView.fail(id);
            }
            return;
        }
        if ("对方不在线".equals(message) || "对方未接收".equals(message) || "传输失败".equals(message)) {
            Alerts.show(message);
        }
    }

    @Override
    public void onConnectionFailed() {
        if (leaving) {
            return;
        }
        boolean wasOffline = offline;
        authView.setTestingAddress(false);
        startOffline(wasOffline ? "本地连接已断开，请重新登录" : "云端连接失败");
        if (mainView != null) {
            resetToHome();
        }
    }

    @Override
    public void onDisconnected() {
        onConnectionFailed();
    }

    private void resetToHome() {
        for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
            prompt.close();
        }
        savePrompts.clear();
        closePopups();
        addWindow = null;
        createWindow = null;
        inviteWindow = null;
        readersWindow = null;
        fileStatesWindow = null;
        pendingCreate = false;
        pendingJoin = "";
        inviteGroupId = "";
        lookupQuery = "";
        lookupUser = "";
        lookupAvatar = Avatar.NONE;
        authView.showRegistration(false);
        homeStage.show();
        homeStage.toFront();
        closeStage(mainStage);
        mainStage = null;
        mainView = null;
    }

    @Override
    public void onPasswordResult(boolean ok, String message) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView != null) {
            mainView.clearPasswords();
        }
    }

    @Override
    public void onAvatarResult(boolean ok, String message, Avatar avatar) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView != null) {
            mainView.setSelfAvatar(avatar);
        }
    }

    @Override
    public void onAvatar(String username, Avatar avatar) {
        if (mainView != null) {
            mainView.setPersonAvatar(username, avatar);
        }
    }

    @Override
    public void refresh() {
        if (mainView == null) {
            return;
        }
        if (supportsHistoryPages()) {
            session.refresh("");
            mainView.refreshHistoryPage();
            return;
        }
        session.refresh(mainView.selected());
        String groupId = mainView.openGroupId();
        if (!groupId.isEmpty()) {
            session.loadGroup(groupId);
        }
    }

    @Override
    public void exit() {
        exitApp();
    }

    @Override
    public void showCreateGroup() {
        if (mainStage == null) {
            return;
        }
        if (createWindow == null) {
            createWindow = new CreateGroupWindow(mainStage, this::createGroup);
        }
        createWindow.show();
    }

    public void showInvite(String groupId) {
        if (mainStage == null || mainView == null || groupId == null || groupId.isEmpty()) {
            return;
        }
        if (inviteWindow == null) {
            inviteWindow = new InviteGroupWindow(mainStage, username -> session.inviteGroup(inviteGroupId, username));
        }
        inviteGroupId = groupId;
        inviteWindow.show(mainView.friendNames());
    }

    public void loadGroup(String groupId) {
        session.loadGroup(groupId);
    }

    public void sendGroup(String groupId, String text, String id, Quote quote, String pieces) {
        session.sendGroup(groupId, text, id, quote, pieces);
    }

    public void renameGroup(String groupId, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (trimmed.codePointCount(0, trimmed.length()) > 32) {
            Alerts.show("群名不能超过32字");
            return;
        }
        session.renameGroup(groupId, trimmed);
    }

    public void acceptGroup(String groupId) {
        pendingJoin = groupId == null ? "" : groupId;
        session.acceptGroup(groupId);
    }

    public void rejectGroup(String groupId) {
        session.rejectGroup(groupId);
    }

    public void leaveGroup(String groupId) {
        session.leaveGroup(groupId);
    }

    public void kickGroup(String groupId, String username) {
        session.kickGroup(groupId, username);
    }

    public void adminGroup(String groupId, String username, boolean admin) {
        session.adminGroup(groupId, username, admin);
    }

    public void disbandGroup(String groupId) {
        session.disbandGroup(groupId);
    }

    public void hideGroup(String groupId) {
        session.hideGroup(groupId);
    }

    public void showReaders(String messageId) {
        session.readers(messageId);
    }

    private void createGroup(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (trimmed.codePointCount(0, trimmed.length()) > 32) {
            Alerts.show("群名不能超过32字");
            return;
        }
        pendingCreate = true;
        session.createGroup(trimmed);
    }

    public void showAddFriend() {
        if (mainStage == null) {
            return;
        }
        if (addWindow == null) {
            addWindow = new AddFriendWindow(mainStage, this::searchFriend, this::addFriend);
        }
        lookupQuery = "";
        lookupUser = "";
        lookupAvatar = Avatar.NONE;
        addWindow.show();
    }

    private void searchFriend(String username) {
        lookupQuery = username;
        lookupUser = "";
        lookupAvatar = Avatar.NONE;
        session.lookup(username);
    }

    @Override
    public void addFriend(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        session.addFriend(username.trim());
    }

    @Override
    public void open(String username) {
        session.history(username);
    }

    @Override
    public boolean supportsHistoryPages() {
        return session.supportsHistoryPages();
    }

    @Override
    public void historyPage(HistoryPage.Request request) {
        session.historyPage(request);
    }

    @Override
    public void sendText(String to, String text, String id, Quote quote, String pieces) {
        session.sendChat(to, text, id, quote, pieces);
    }

    @Override
    public void sendFile(String to, File file, String id, Quote quote) {
        if (!session.offerFile(to, file, id, quote) && mainView != null) {
            mainView.fail(id);
        }
    }

    @Override
    public void sendGroupFile(String groupId, File file, String id, Quote quote) {
        session.offerGroupFile(groupId, file, id, quote);
    }

    @Override
    public void cancelFile(String id) {
        session.cancelOffer(id);
    }

    @Override
    public void showFileStates(String id) {
        session.fileStates(id);
    }

    @Override
    public void accept(String username) {
        session.accept(username);
    }

    @Override
    public void reject(String username) {
        session.reject(username);
    }

    @Override
    public void unfriend(String username) {
        session.unfriend(username);
    }

    @Override
    public void hideMessage(String id) {
        session.hideMessage(id);
    }

    @Override
    public void recallMessage(String id) {
        session.recallMessage(id);
    }

    @Override
    public void hideGroupMessage(String groupId, String id) {
        session.hideGroupMessage(groupId, id);
    }

    @Override
    public void recallGroupMessage(String groupId, String id) {
        session.recallGroupMessage(groupId, id);
    }

    @Override
    public void markRead(String username) {
        session.read(username);
    }

    @Override
    public void markGroupRead(String groupId) {
        session.openGroup(groupId);
    }

    @Override
    public void changePassword(String oldPassword, String newPassword) {
        session.changePassword(oldPassword, newPassword);
    }

    @Override
    public void uploadAvatar(String mime, String data) {
        session.setAvatar(mime, data);
    }

    @Override
    public void clearAvatar() {
        session.clearAvatar();
    }

    private void ensureMain(String selfName, String color) {
        if (mainStage != null) {
            return;
        }
        mainView = new MainView(this, selfName, color);
        mainStage = new Stage();
        mainStage.setTitle("Chat · " + selfName + (offline ? " · 本地" : " · 云端"));
        mainStage.setScene(Styles.scene(mainView.root(), 1080, 720));
        mainStage.setOnCloseRequest(event -> {
            if (leaving) {
                return;
            }
            event.consume();
            exitApp();
        });
    }

    private void closeHome(WindowEvent event) {
        if (leaving) {
            return;
        }
        event.consume();
        exitApp();
    }

    private void exitApp() {
        if (leaving) {
            return;
        }
        leaving = true;
        authTimeout.stop();
        session.close();
        for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
            prompt.close();
        }
        savePrompts.clear();
        closePopups();
        closeStage(mainStage);
        closeStage(homeStage);
    }

    private void closePopups() {
        if (addWindow != null) {
            addWindow.close();
        }
        if (createWindow != null) {
            createWindow.close();
        }
        if (inviteWindow != null) {
            inviteWindow.close();
        }
        if (readersWindow != null) {
            readersWindow.close();
        }
        if (fileStatesWindow != null) {
            fileStatesWindow.close();
        }
    }

    private Window activeWindow() {
        if (mainStage != null && mainStage.isShowing()) {
            return mainStage;
        }
        if (homeStage.isShowing()) {
            return homeStage;
        }
        return null;
    }

    private static void closeStage(Stage stage) {
        if (stage != null) {
            stage.close();
        }
    }
}
