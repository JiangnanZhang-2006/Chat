package qq.client.ui;

import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import qq.client.ClientListener;
import qq.client.ClientSession;
import qq.client.Endpoint;
import qq.client.OfflineService;

import javax.net.ssl.SSLException;
import java.io.IOException;
import qq.protocol.Avatar;
import qq.protocol.ChatRecord;
import qq.protocol.ChatTexts;
import qq.protocol.GroupLine;
import qq.protocol.GroupView;
import qq.protocol.PersonView;
import qq.protocol.Quote;
import qq.protocol.SessionView;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ClientUi implements ClientListener, ShellActions {
    private final Stage homeStage;
    private ClientSession session;
    private Endpoint localEndpoint;
    private boolean offline;
    private long connectionAttempt;
    private final Map<String, SaveDirectoryPrompt> savePrompts = new HashMap<>();
    private HomeView homeView;
    private RegisterView registerView;
    private LoginView loginView;
    private MainView mainView;
    private Stage registerStage;
    private Stage loginStage;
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
    private boolean navigating;
    private boolean mainReady;

    public ClientUi(Stage homeStage) {
        this.homeStage = homeStage;
        this.session = new ClientSession(this);
    }

    public void open() {
        homeView = new HomeView(System.getProperty("qq.online.endpoint", "frp-shy.com:57439"),
                this::switchMode, this::retryMode, this::showRegister, this::showLogin);
        homeStage.setTitle("仿 QQ");
        homeStage.setScene(Styles.scene(homeView.root(), 480, 260));
        homeStage.setOnCloseRequest(this::closeHome);
        homeStage.show();
        startOnline();
    }

    private void switchMode() {
        session.close();
        session = new ClientSession(this);
        if (offline) {
            startOnline();
        } else {
            startOffline("");
        }
    }

    private void retryMode() {
        if (offline) {
            startOffline("");
        } else {
            startOnline();
        }
    }

    private void startOnline() {
        offline = false;
        long attempt = ++connectionAttempt;
        Endpoint endpoint;
        try {
            endpoint = Endpoint.online(homeView.host());
        } catch (IllegalArgumentException ex) {
            if (homeView.host().isBlank()) {
                startOffline("尚未配置在线服务器。");
            } else {
                homeView.update(false, "请输入有效的服务器域名和端口，再点重试。", false, false);
            }
            return;
        }
        homeView.update(false, "正在连接在线服务器…", true, false);
        Thread.startVirtualThread(() -> {
            try {
                endpoint.probe();
                ifCurrent(attempt, () -> homeView.update(false, "已连接在线服务器。", false, true));
            } catch (IOException ex) {
                Throwable cause = ex;
                while (cause.getCause() != null && !(cause instanceof SSLException)) {
                    cause = cause.getCause();
                }
                String message = cause instanceof SSLException
                        ? "无法验证在线服务端的 TLS 连接。" : "无法连接在线服务器。";
                ifCurrent(attempt, () -> startOffline(message));
            }
        });
    }

    private void startOffline(String notice) {
        offline = true;
        localEndpoint = null;
        long attempt = ++connectionAttempt;
        homeView.update(true, notice + "正在启动本地服务…", true, false);
        Thread.startVirtualThread(() -> {
            try {
                Endpoint endpoint = OfflineService.connect();
                ifCurrent(attempt, () -> {
                    localEndpoint = endpoint;
                    homeView.update(true, notice + "本地服务已就绪。", false, true);
                });
            } catch (IOException ex) {
                ifCurrent(attempt, () -> homeView.update(true, notice + ex.getMessage(), false, false));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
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
        return mainView != null && username != null && username.equals(mainView.selected());
    }

    @Override
    public void onRegisterOk() {
        Alerts.show("注册成功");
        navigating = true;
        hide(registerStage);
        navigating = false;
        showLogin();
    }

    @Override
    public void onFailed(String message) {
        Alerts.show(message);
    }

    @Override
    public void onSnapshot(boolean login, String selfName, String color, Avatar avatar, List<PersonView> friends,
                           List<PersonView> requests, List<PersonView> outgoing, List<SessionView> sessions,
                           List<GroupView> groups) {
        if (login) {
            ensureMain(selfName, color);
            mainView.apply(color, avatar, friends, requests, outgoing, sessions);
            mainView.applyGroups(groups);
            mainReady = true;
            mainStage.show();
            mainStage.toFront();
            navigating = true;
            closeStage(loginStage);
            closeStage(registerStage);
            closeStage(homeStage);
            navigating = false;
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
        if (mainView.appendGroupLines(groupId, lines)) {
            session.openGroup(groupId);
        }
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
        session.read(username);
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
        resetToHome();
        startOffline(wasOffline ? "本地连接已断开，请重新登录。" : "在线连接失败，已切换到离线模式。");
    }

    @Override
    public void onDisconnected() {
        onConnectionFailed();
    }

    private void resetToHome() {
        session.close();
        session = new ClientSession(this);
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
        navigating = true;
        showHome();
        closeStage(registerStage);
        closeStage(loginStage);
        closeStage(mainStage);
        registerStage = null;
        loginStage = null;
        mainStage = null;
        registerView = null;
        loginView = null;
        mainView = null;
        mainReady = false;
        navigating = false;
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

    private void showRegister() {
        homeStage.hide();
        if (registerStage == null) {
            registerView = new RegisterView(this::submitRegister, this::backFromRegister);
            registerStage = new Stage();
            registerStage.setTitle(offline ? "离线注册" : "在线注册");
            registerStage.setScene(Styles.scene(registerView.root(), 420, 280));
            registerStage.setOnCloseRequest(event -> {
                if (!leaving && !navigating) {
                    showHome();
                }
            });
        }
        registerStage.show();
        registerStage.toFront();
    }

    private void showLogin() {
        homeStage.hide();
        if (loginStage == null) {
            loginView = new LoginView(this::submitLogin, this::backFromLogin);
            loginStage = new Stage();
            loginStage.setTitle(offline ? "离线登录" : "在线登录");
            loginStage.setScene(Styles.scene(loginView.root(), 420, 280));
            loginStage.setOnCloseRequest(event -> {
                if (!leaving && !navigating) {
                    showHome();
                }
            });
        }
        loginStage.show();
        loginStage.toFront();
    }

    private void submitRegister() {
        Endpoint endpoint = selectedEndpoint();
        if (endpoint != null) {
            session.register(endpoint, registerView.username(), registerView.password());
        }
    }

    private void submitLogin() {
        Endpoint endpoint = selectedEndpoint();
        if (endpoint != null) {
            session.login(endpoint, loginView.username(), loginView.password());
        }
    }

    private Endpoint selectedEndpoint() {
        if (offline) {
            return localEndpoint;
        }
        try {
            return Endpoint.online(homeView.host());
        } catch (IllegalArgumentException ex) {
            Alerts.show("请返回首页填写有效的在线服务器地址。");
            return null;
        }
    }

    private void backFromRegister() {
        navigating = true;
        hide(registerStage);
        navigating = false;
        showHome();
    }

    private void backFromLogin() {
        navigating = true;
        hide(loginStage);
        navigating = false;
        showHome();
    }

    private void showHome() {
        homeStage.show();
        homeStage.toFront();
    }

    private void ensureMain(String selfName, String color) {
        if (mainStage != null) {
            return;
        }
        mainView = new MainView(this, selfName, color);
        mainStage = new Stage();
        mainStage.setTitle(selfName + (offline ? " · 离线" : " · 在线"));
        mainStage.setScene(Styles.scene(mainView.root(), 1080, 720));
        mainStage.setOnCloseRequest(event -> {
            if (leaving || navigating) {
                return;
            }
            event.consume();
            exitApp();
        });
    }

    private void closeHome(WindowEvent event) {
        if (leaving || navigating || mainReady) {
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
        session.close();
        for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
            prompt.close();
        }
        savePrompts.clear();
        closePopups();
        closeStage(registerStage);
        closeStage(loginStage);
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

    private static void hide(Stage stage) {
        if (stage != null) {
            stage.hide();
        }
    }

    private static void closeStage(Stage stage) {
        if (stage != null) {
            stage.close();
        }
    }
}
