package chat.client.ui;

import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import chat.protocol.Avatar;

public final class UserBar extends HBox {
    private static final double GAP = 6;

    private final StackPane portraitSlot = new StackPane();
    private final Label name = new Label();
    private final VBox panel = new VBox();
    private final EventHandler<MouseEvent> outsidePress = this::onPress;
    private final EventHandler<MouseEvent> barRelease = this::onRelease;
    private final EventHandler<KeyEvent> escape = this::hideOnEscape;
    private boolean armed;
    private boolean openAtPress;

    public UserBar(Runnable onAccount, Runnable onRefresh, Runnable onCheckUpdates, Runnable onExit) {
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

        HBox themes = Theme.choices();
        themes.getStyleClass().add("user-menu-themes");
        themes.setMaxWidth(Double.MAX_VALUE);
        themes.setMinHeight(36);
        themes.setPrefHeight(36);
        themes.setMaxHeight(36);
        themes.setAlignment(Pos.CENTER_LEFT);
        CheckBox reduceMotion = Motion.reduceToggle();
        reduceMotion.getStyleClass().add("user-menu-item");
        reduceMotion.setMaxWidth(Double.MAX_VALUE);
        panel.getStyleClass().add("user-menu");
        panel.setManaged(false);
        panel.setVisible(false);
        panel.setMouseTransparent(true);
        panel.getChildren().addAll(
                item("账号", onAccount),
                themes,
                reduceMotion,
                item("刷新", onRefresh),
                item("检查更新", onCheckUpdates),
                item("退出", onExit));
        Theme.paint(panel);
        Theme.listen(panel, () -> Theme.paint(panel));
        sceneProperty().addListener((obs, previous, scene) -> {
            if (previous != null) {
                previous.removeEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
                previous.removeEventFilter(MouseEvent.MOUSE_RELEASED, barRelease);
                previous.removeEventFilter(KeyEvent.KEY_PRESSED, escape);
            }
            if (scene != null) {
                scene.addEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
                scene.addEventFilter(MouseEvent.MOUSE_RELEASED, barRelease);
                scene.addEventFilter(KeyEvent.KEY_PRESSED, escape);
            }
        });
    }

    public void setProfile(String username, String color, Avatar avatar) {
        name.setText(username == null ? "" : username);
        Portrait portrait = new Portrait(username, color, avatar, 22);
        portrait.hideDot();
        portrait.setMouseTransparent(true);
        portraitSlot.getChildren().setAll(portrait);
    }

    private Button item(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("user-menu-item");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setPrefHeight(36);
        button.setMinHeight(36);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> {
            hide();
            action.run();
        });
        return button;
    }

    private void onPress(MouseEvent event) {
        armed = covers(this, event);
        openAtPress = isOpen();
        if (!armed && isOpen() && !covers(panel, event)) {
            hide();
        }
    }

    private void onRelease(MouseEvent event) {
        if (!armed) {
            return;
        }
        armed = false;
        if (!covers(this, event)) {
            return;
        }
        if (openAtPress) {
            hide();
            return;
        }
        open();
        event.consume();
    }

    private void hideOnEscape(KeyEvent event) {
        if (!isOpen() || event.getCode() != KeyCode.ESCAPE) {
            return;
        }
        hide();
        event.consume();
    }

    private boolean covers(Node node, MouseEvent event) {
        Bounds bounds = node.localToScreen(node.getBoundsInLocal());
        return bounds != null && bounds.contains(event.getScreenX(), event.getScreenY());
    }

    private boolean isOpen() {
        return panel.isVisible() && panel.getParent() != null;
    }

    private void hide() {
        panel.setVisible(false);
        panel.setMouseTransparent(true);
    }

    private void open() {
        Scene scene = getScene();
        Parent root = scene == null ? null : scene.getRoot();
        if (!(root instanceof StackPane shell)) {
            return;
        }
        if (panel.getParent() != shell) {
            shell.getChildren().add(panel);
        }
        panel.toFront();
        panel.setVisible(true);
        panel.setMouseTransparent(false);
        panel.applyCss();
        double width = 180;
        double menuHeight = panel.prefHeight(width);
        if (!Double.isFinite(menuHeight) || menuHeight < 36) {
            menuHeight = 36 * panel.getChildren().size() + 12;
        }
        panel.resize(width, menuHeight);
        panel.layout();
        Bounds bounds = localToScene(getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        panel.setLayoutX(bounds.getMinX());
        panel.setLayoutY(Math.max(8, bounds.getMinY() - menuHeight - GAP));
        Motion.pop(panel, 0, 6);
    }
}
