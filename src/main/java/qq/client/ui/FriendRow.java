package qq.client.ui;

import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

public final class FriendRow {
    private final StringProperty username = new SimpleStringProperty();
    private final StringProperty status = new SimpleStringProperty();
    private final IntegerProperty unread = new SimpleIntegerProperty();
    private boolean online;

    public FriendRow(String username, boolean online, int unread) {
        this.username.set(username);
        this.unread.set(unread);
        setOnline(online);
    }

    public String username() {
        return username.get();
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean value) {
        online = value;
        status.set(value ? "在线" : "离线");
    }

    public void setUnread(int count) {
        unread.set(count);
    }

    public StringProperty usernameProperty() {
        return username;
    }

    public StringProperty statusProperty() {
        return status;
    }

    public IntegerProperty unreadProperty() {
        return unread;
    }
}
