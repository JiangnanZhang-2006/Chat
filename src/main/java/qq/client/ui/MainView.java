package qq.client.ui;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import qq.protocol.FriendView;

import java.util.List;
import java.util.Map;

public final class MainView {
    private final MenuActions actions;
    private final ObservableList<FriendRow> friendRows = FXCollections.observableArrayList();
    private final ObservableList<String> requestRows = FXCollections.observableArrayList();
    private final TableView<FriendRow> friends = new TableView<>(friendRows);
    private final TableView<String> requests = new TableView<>(requestRows);
    private final TextField addName = new TextField();
    private final Button add = new Button("添加好友");
    private final Button refresh = new Button("刷新好友");
    private final Button exit = new Button("退出");

    public MainView(MenuActions actions) {
        this.actions = actions;
        add.getStyleClass().add("primary");
        refresh.getStyleClass().add("primary");
        add.setOnAction(event -> submitAdd());
        refresh.setOnAction(event -> actions.onRefresh());
        exit.setOnAction(event -> actions.onExit());
        buildFriends();
        buildRequests();
    }

    public Parent root() {
        addName.setPromptText("用户名");
        HBox addRow = new HBox(8, addName, add);
        HBox.setHgrow(addName, Priority.ALWAYS);
        HBox commands = new HBox(12, refresh, exit);
        VBox box = new VBox(12,
                new Label("好友"),
                friends,
                new Label("申请"),
                requests,
                addRow,
                commands);
        box.setPadding(new Insets(16));
        VBox.setVgrow(friends, Priority.ALWAYS);
        VBox.setVgrow(requests, Priority.ALWAYS);
        return box;
    }

    public void showData(List<FriendView> nextFriends, List<String> nextRequests, Map<String, Integer> unread) {
        friendRows.clear();
        for (FriendView friend : nextFriends) {
            int count = 0;
            if (unread != null) {
                count = unread.getOrDefault(friend.username(), 0);
            }
            friendRows.add(new FriendRow(friend.username(), friend.online(), count));
        }
        requestRows.setAll(nextRequests);
    }

    public void addRequest(String from) {
        if (from == null || from.isEmpty() || requestRows.contains(from)) {
            return;
        }
        requestRows.add(from);
    }

    public void removeRequest(String username) {
        requestRows.remove(username);
    }

    public void addOrUpdateFriend(String username, boolean online, int unread) {
        if (username == null || username.isEmpty()) {
            return;
        }
        for (FriendRow row : friendRows) {
            if (username.equals(row.username())) {
                row.setOnline(online);
                return;
            }
        }
        friendRows.add(new FriendRow(username, online, unread));
    }

    public void setOnline(String username, boolean online) {
        for (FriendRow row : friendRows) {
            if (username.equals(row.username())) {
                row.setOnline(online);
                return;
            }
        }
    }

    public void setUnread(String username, int count) {
        for (FriendRow row : friendRows) {
            if (username.equals(row.username())) {
                row.setUnread(count);
                return;
            }
        }
    }

    private void submitAdd() {
        String name = addName.getText() == null ? "" : addName.getText();
        actions.onAddFriend(name);
        if (!name.isBlank()) {
            addName.clear();
        }
    }

    void open(FriendRow row) {
        actions.onOpenFriend(row);
    }

    void accept(String username) {
        actions.onAccept(username);
    }

    void reject(String username) {
        actions.onReject(username);
    }

    private void buildFriends() {
        TableColumn<FriendRow, String> name = new TableColumn<>("用户名");
        name.setCellValueFactory(data -> data.getValue().usernameProperty());
        name.setPrefWidth(180);
        TableColumn<FriendRow, String> status = new TableColumn<>("在线状态");
        status.setCellValueFactory(data -> data.getValue().statusProperty());
        status.setPrefWidth(120);
        TableColumn<FriendRow, Number> unread = new TableColumn<>("未读数");
        unread.setCellValueFactory(data -> data.getValue().unreadProperty());
        unread.setPrefWidth(80);
        friends.getColumns().add(name);
        friends.getColumns().add(status);
        friends.getColumns().add(unread);
        friends.setPlaceholder(new Label(""));
        friends.setRowFactory(table -> new FriendClickRow(this));
    }

    private void buildRequests() {
        TableColumn<String, String> name = new TableColumn<>("对方用户名");
        name.setCellValueFactory(data -> new SimpleStringProperty(data.getValue()));
        name.setPrefWidth(220);
        TableColumn<String, String> ops = new TableColumn<>("");
        ops.setCellValueFactory(data -> new SimpleStringProperty(data.getValue()));
        ops.setCellFactory(column -> new RequestActionsCell(this));
        ops.setPrefWidth(160);
        requests.getColumns().add(name);
        requests.getColumns().add(ops);
        requests.setPlaceholder(new Label(""));
    }
}

interface MenuActions {
    void onOpenFriend(FriendRow row);

    void onAccept(String username);

    void onReject(String username);

    void onAddFriend(String username);

    void onRefresh();

    void onExit();
}

final class FriendClickRow extends TableRow<FriendRow> {
    FriendClickRow(MainView view) {
        setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || isEmpty() || getItem() == null) {
                return;
            }
            view.open(getItem());
        });
    }
}

final class RequestActionsCell extends TableCell<String, String> {
    private final Button accept = new Button("同意");
    private final Button reject = new Button("拒绝");
    private final HBox box = new HBox(8, accept, reject);

    RequestActionsCell(MainView view) {
        accept.setOnAction(event -> view.accept(getItem()));
        reject.setOnAction(event -> view.reject(getItem()));
    }

    @Override
    protected void updateItem(String item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            return;
        }
        setGraphic(box);
    }
}
