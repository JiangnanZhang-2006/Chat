package qq.client.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import qq.protocol.Avatar;

public final class UserBar extends HBox {
    private final StackPane portraitSlot = new StackPane();
    private final Label name = new Label();
    private final ContextMenu menu = new ContextMenu();
    private boolean skipOpen;

    public UserBar(Runnable onAccount, Runnable onRefresh, Runnable onExit) {
        getStyleClass().add("user-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(8);
        setPadding(new Insets(10, 12, 10, 12));
        setMinWidth(0);
        setPrefWidth(0);
        setMaxWidth(Double.MAX_VALUE);
        name.getStyleClass().add("user-bar-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        Label gear = new Label("\u2699");
        gear.getStyleClass().add("user-gear");
        gear.setMouseTransparent(true);
        portraitSlot.setMouseTransparent(true);
        name.setMouseTransparent(true);
        getChildren().addAll(portraitSlot, name, gear);

        MenuItem account = new MenuItem("账号");
        account.setOnAction(event -> onAccount.run());
        CustomMenuItem themes = new CustomMenuItem(Theme.choices());
        themes.setHideOnClick(false);
        MenuItem refresh = new MenuItem("刷新");
        refresh.setOnAction(event -> onRefresh.run());
        MenuItem exit = new MenuItem("退出");
        exit.setOnAction(event -> onExit.run());
        menu.getItems().addAll(account, themes, refresh, exit);
        menu.getStyleClass().add("user-menu");
        menu.setAutoHide(true);
        menu.setHideOnEscape(true);
        menu.setOnHidden(event -> {
            skipOpen = true;
            Platform.runLater(() -> skipOpen = false);
        });
        Theme.paint(menu);
        Theme.listen(() -> Theme.paint(menu));
        setOnMouseClicked(event -> toggle());
    }

    public void setProfile(String username, String color, Avatar avatar) {
        name.setText(username == null ? "" : username);
        Portrait portrait = new Portrait(username, color, avatar, 22);
        portrait.hideDot();
        portrait.setMouseTransparent(true);
        portraitSlot.getChildren().setAll(portrait);
    }

    private void toggle() {
        if (skipOpen || menu.isShowing()) {
            menu.hide();
            return;
        }
        Theme.paint(menu);
        menu.show(this, Side.TOP, 0, 0);
    }
}
