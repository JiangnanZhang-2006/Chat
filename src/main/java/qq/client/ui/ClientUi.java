package qq.client.ui;

import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import qq.client.ClientListener;
import qq.client.ClientSession;
import qq.protocol.FriendView;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ClientUi implements ClientListener, MenuActions {
    private final Stage homeStage;
    private final ClientSession session;
    private final Map<String, ChatView> chats = new HashMap<>();
    private final Map<String, SaveDirectoryPrompt> savePrompts = new HashMap<>();
    private HomeView homeView;
    private RegisterView registerView;
    private LoginView loginView;
    private MainView mainView;
    private Stage registerStage;
    private Stage loginStage;
    private Stage mainStage;
    private boolean leaving;
    private boolean navigating;
    private boolean mainReady;

    public ClientUi(Stage homeStage) {
        this.homeStage = homeStage;
        this.session = new ClientSession(this);
    }

    public void open() {
        homeView = new HomeView(this::showRegister, this::showLogin);
        homeStage.setTitle("首页");
        homeStage.setScene(Styles.scene(homeView.root(), 420, 220));
        homeStage.setOnCloseRequest(this::closeHome);
        homeStage.show();
    }

    @Override
    public boolean isChatOpen(String username) {
        return chats.containsKey(username);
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
    public void onLoginOk(List<FriendView> friends, List<String> requests, Map<String, Integer> unread) {
        ensureMain();
        mainView.showData(friends, requests, unread);
        mainReady = true;
        mainStage.show();
        mainStage.toFront();
        navigating = true;
        closeStage(loginStage);
        closeStage(registerStage);
        closeStage(homeStage);
        navigating = false;
    }

    @Override
    public void onFailed(String message) {
        Alerts.show(message);
    }

    @Override
    public void onFriendRequest(String from) {
        if (mainView != null) {
            mainView.addRequest(from);
        }
    }

    @Override
    public void onFriendAccepted(String username, boolean online, String message) {
        if (mainView != null) {
            mainView.removeRequest(username);
            mainView.addOrUpdateFriend(username, online, session.unreadCount(username));
        }
        Alerts.show(message);
    }

    @Override
    public void onFriendRejected(String username, String message) {
        Alerts.show(message);
    }

    @Override
    public void onPresence(String username, boolean online) {
        if (mainView != null) {
            mainView.setOnline(username, online);
        }
    }

    @Override
    public void onRefresh(List<FriendView> friends, List<String> requests, Map<String, Integer> unread) {
        if (mainView != null) {
            mainView.showData(friends, requests, unread);
        }
    }

    @Override
    public void onChatLine(String username, String line) {
        ChatView chat = chats.get(username);
        if (chat != null) {
            chat.appendLine(line);
        }
    }

    @Override
    public void onUnread(String username, int count) {
        if (mainView != null) {
            mainView.setUnread(username, count);
        }
    }

    @Override
    public void onChatFailed(String username, String id, String message) {
        ChatView chat = chats.get(username);
        if (chat != null) {
            chat.markUndelivered(id);
        }
        Alerts.show(message);
    }

    @Override
    public void onAddFriendResult(String username, String message, boolean online) {
        Alerts.show(message);
        if (!"已成为好友".equals(message) || mainView == null) {
            return;
        }
        mainView.removeRequest(username);
        mainView.addOrUpdateFriend(username, online, session.unreadCount(username));
    }

    @Override
    public void onAcceptResult(boolean ok, String username, boolean online, String message) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView == null) {
            return;
        }
        mainView.removeRequest(username);
        mainView.addOrUpdateFriend(username, online, session.unreadCount(username));
    }

    @Override
    public void onRejectResult(boolean ok, String username, String message) {
        if (!ok) {
            Alerts.show(message);
            return;
        }
        if (mainView != null) {
            mainView.removeRequest(username);
        }
    }

    @Override
    public void onFileIncoming(String from, String filename, long length, AtomicBoolean valid) {
        if (valid == null || !valid.get()) {
            return;
        }
        SaveDirectoryPrompt previous = savePrompts.remove(from);
        if (previous != null) {
            previous.close();
        }
        SaveDirectoryPrompt prompt = new SaveDirectoryPrompt(filename, length, valid);
        savePrompts.put(from, prompt);
        File directory = prompt.choose(activeWindow());
        savePrompts.remove(from, prompt);
        if (directory == null || !valid.get()) {
            return;
        }
        session.acceptFile(from, directory, filename);
    }

    @Override
    public void onFileCancel(String from) {
        if (from == null || from.isEmpty()) {
            for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
                prompt.close();
            }
            savePrompts.clear();
            return;
        }
        SaveDirectoryPrompt prompt = savePrompts.get(from);
        if (prompt != null) {
            prompt.close();
        }
    }

    @Override
    public void onFileResult(String message, List<String> stoppedPeers) {
        if (stoppedPeers != null) {
            for (String peer : stoppedPeers) {
                ChatView chat = chats.get(peer);
                if (chat != null) {
                    chat.setWaiting(false);
                }
            }
        }
        Alerts.show(message);
    }

    @Override
    public void onOutgoingReady(String peer) {
        ChatView chat = chats.get(peer);
        if (chat != null) {
            chat.setWaiting(false);
        }
    }

    @Override
    public void onDisconnected() {
        if (leaving) {
            return;
        }
        Alerts.show("连接已断开");
    }

    @Override
    public void onOpenFriend(FriendRow row) {
        if (row == null) {
            return;
        }
        if (!row.isOnline()) {
            Alerts.show("该用户不在线，不能聊天");
            return;
        }
        String name = row.username();
        ChatView existing = chats.get(name);
        if (existing != null) {
            existing.focus();
            return;
        }
        ChatView chat = new ChatView(session, name);
        chats.put(name, chat);
        chat.whenClosed(() -> chats.remove(name, chat));
        chat.appendLines(session.drainUnread(name));
        row.setUnread(0);
        chat.show();
    }

    @Override
    public void onAccept(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        session.accept(username);
    }

    @Override
    public void onReject(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        session.reject(username);
    }

    @Override
    public void onAddFriend(String username) {
        if (username == null || username.isBlank()) {
            Alerts.show("用户名不能为空");
            return;
        }
        session.addFriend(username.trim());
    }

    @Override
    public void onRefresh() {
        session.refresh();
    }

    @Override
    public void onExit() {
        exitApp();
    }

    private void showRegister() {
        homeStage.hide();
        if (registerStage == null) {
            registerView = new RegisterView(this::submitRegister, this::backFromRegister);
            registerStage = new Stage();
            registerStage.setTitle("注册");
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
            loginStage.setTitle("登录");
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
        String host = homeView.host();
        if (host.isBlank()) {
            Alerts.show("请填写服务器地址");
            return;
        }
        session.register(host, registerView.username(), registerView.password());
    }

    private void submitLogin() {
        String host = homeView.host();
        if (host.isBlank()) {
            Alerts.show("请填写服务器地址");
            return;
        }
        session.login(host, loginView.username(), loginView.password());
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

    private void ensureMain() {
        if (mainStage != null) {
            return;
        }
        mainView = new MainView(this);
        mainStage = new Stage();
        mainStage.setTitle("主菜单");
        mainStage.setScene(Styles.scene(mainView.root(), 720, 560));
        mainStage.setOnCloseRequest(event -> {
            if (leaving) {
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
        for (ChatView chat : List.copyOf(chats.values())) {
            chat.closeWindow();
        }
        chats.clear();
        for (SaveDirectoryPrompt prompt : List.copyOf(savePrompts.values())) {
            prompt.close();
        }
        savePrompts.clear();
        closeStage(registerStage);
        closeStage(loginStage);
        closeStage(mainStage);
        closeStage(homeStage);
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
