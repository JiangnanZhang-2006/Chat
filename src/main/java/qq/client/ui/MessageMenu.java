package qq.client.ui;

import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

public final class MessageMenu {
    private static final double WIDTH = 160;
    private static final double ROW = 36;
    private static final String[] BEFORE = {"转发", "引用", "删除", "撤回"};
    private static final String[] AFTER = {"翻译"};

    private final VBox panel = new VBox();
    private final EventHandler<MouseEvent> outsidePress = this::onPress;
    private final EventHandler<KeyEvent> escape = this::hideOnEscape;
    private String payload = "";
    private Runnable multi = () -> {
    };

    public MessageMenu() {
        panel.getStyleClass().add("message-menu");
        panel.setManaged(false);
        panel.setVisible(false);
        panel.setMouseTransparent(true);
        panel.setPickOnBounds(true);
        panel.setMinWidth(WIDTH);
        panel.setPrefWidth(WIDTH);
        panel.setMaxWidth(WIDTH);
        panel.getChildren().add(copyItem());
        for (String label : BEFORE) {
            panel.getChildren().add(lockedItem(label));
        }
        panel.getChildren().add(multiItem());
        for (String label : AFTER) {
            panel.getChildren().add(lockedItem(label));
        }
        Theme.paint(panel);
        Theme.listen(() -> Theme.paint(panel));
        panel.sceneProperty().addListener((obs, previous, scene) -> bind(previous, scene));
    }

    public void show(Node anchor, double screenX, double screenY, String text, Runnable onMulti) {
        payload = text == null ? "" : text;
        multi = onMulti == null ? () -> {
        } : onMulti;
        Scene scene = anchor == null ? null : anchor.getScene();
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
        double height = panel.prefHeight(WIDTH);
        if (!Double.isFinite(height) || height < ROW) {
            height = ROW * panel.getChildren().size() + 12;
        }
        panel.resize(WIDTH, height);
        panel.layout();
        Point2D local = shell.screenToLocal(screenX, screenY);
        if (local == null) {
            hide();
            return;
        }
        double limitX = Math.max(8, shell.getWidth() - WIDTH - 8);
        double limitY = Math.max(8, shell.getHeight() - height - 8);
        panel.setLayoutX(Math.min(Math.max(8, local.getX()), limitX));
        panel.setLayoutY(Math.min(Math.max(8, local.getY()), limitY));
    }

    public void hide() {
        panel.setVisible(false);
        panel.setMouseTransparent(true);
    }

    private Button copyItem() {
        Button button = new Button("复制");
        button.getStyleClass().add("message-menu-copy");
        button.setFocusTraversable(false);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setMinHeight(ROW);
        button.setPrefHeight(ROW);
        button.setMaxHeight(ROW);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(payload);
            Clipboard.getSystemClipboard().setContent(content);
            hide();
        });
        return button;
    }

    private Button multiItem() {
        Button button = new Button("多选");
        button.getStyleClass().add("message-menu-copy");
        button.setFocusTraversable(false);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setMinHeight(ROW);
        button.setPrefHeight(ROW);
        button.setMaxHeight(ROW);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> {
            Runnable action = multi;
            hide();
            action.run();
        });
        return button;
    }

    private Label lockedItem(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("message-menu-locked");
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinHeight(ROW);
        label.setPrefHeight(ROW);
        label.setMaxHeight(ROW);
        label.setAlignment(Pos.CENTER_LEFT);
        return label;
    }

    private void bind(Scene previous, Scene scene) {
        if (previous != null) {
            previous.removeEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
            previous.removeEventFilter(KeyEvent.KEY_PRESSED, escape);
        }
        if (scene != null) {
            scene.addEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
            scene.addEventFilter(KeyEvent.KEY_PRESSED, escape);
        }
    }

    private void onPress(MouseEvent event) {
        if (!panel.isVisible() || covers(event)) {
            return;
        }
        hide();
    }

    private void hideOnEscape(KeyEvent event) {
        if (!panel.isVisible() || event.getCode() != KeyCode.ESCAPE) {
            return;
        }
        hide();
        event.consume();
    }

    private boolean covers(MouseEvent event) {
        Bounds bounds = panel.localToScreen(panel.getBoundsInLocal());
        return bounds != null && bounds.contains(event.getScreenX(), event.getScreenY());
    }
}
