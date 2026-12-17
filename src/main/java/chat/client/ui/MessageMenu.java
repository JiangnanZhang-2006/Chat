package chat.client.ui;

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
    private static final String[] AFTER = {"翻译"};

    private final VBox panel = new VBox();
    private final Button forwardButton;
    private final Button quoteButton;
    private final Button deleteButton;
    private final Button recallButton;
    private final EventHandler<MouseEvent> outsidePress = this::onPress;
    private final EventHandler<KeyEvent> escape = this::hideOnEscape;
    private String payload = "";
    private Runnable multi = () -> {
    };
    private Runnable forward = () -> {
    };
    private Runnable deleteAction = () -> {
    };
    private Runnable recallAction = () -> {
    };
    private Runnable quoteAction = () -> {
    };

    public MessageMenu() {
        this(false);
    }

    public MessageMenu(boolean history) {
        forwardButton = actionItem("转发", () -> {
            Runnable action = forward;
            hide();
            action.run();
        });
        deleteButton = actionItem("删除", () -> {
            Runnable action = deleteAction;
            hide();
            action.run();
        });
        recallButton = actionItem("撤回", () -> {
            Runnable action = recallAction;
            hide();
            action.run();
        });
        quoteButton = history ? null : actionItem("引用", () -> {
            Runnable action = quoteAction;
            hide();
            action.run();
        });
        panel.getStyleClass().add("message-menu");
        panel.setManaged(false);
        panel.setVisible(false);
        panel.setMouseTransparent(true);
        panel.setPickOnBounds(true);
        panel.setMinWidth(WIDTH);
        panel.setPrefWidth(WIDTH);
        panel.setMaxWidth(WIDTH);
        panel.getChildren().add(copyItem());
        panel.getChildren().add(forwardButton);
        if (!history) {
            panel.getChildren().add(quoteButton);
            panel.getChildren().add(deleteButton);
            panel.getChildren().add(recallButton);
        }
        panel.getChildren().add(multiItem());
        if (!history) {
            for (String label : AFTER) {
                panel.getChildren().add(lockedItem(label));
            }
        }
        Theme.paint(panel);
        Theme.listen(panel, () -> Theme.paint(panel));
        panel.sceneProperty().addListener((obs, previous, scene) -> bind(previous, scene));
    }

    public boolean open() {
        return panel.isVisible();
    }

    public void show(Node anchor, double screenX, double screenY, String text, Runnable onMulti) {
        show(anchor, screenX, screenY, text, onMulti, null);
    }

    public void show(Node anchor, double screenX, double screenY, String text, Runnable onMulti, Runnable onForward) {
        show(anchor, screenX, screenY, text, onMulti, onForward, null, null, null);
    }

    public void show(Node anchor, double screenX, double screenY, String text, Runnable onMulti, Runnable onForward,
                     Runnable onDelete, Runnable onRecall) {
        show(anchor, screenX, screenY, text, onMulti, onForward, onDelete, onRecall, null);
    }

    public void show(Node anchor, double screenX, double screenY, String text, Runnable onMulti, Runnable onForward,
                     Runnable onDelete, Runnable onRecall, Runnable onQuote) {
        payload = text == null ? "" : text;
        multi = onMulti == null ? () -> {
        } : onMulti;
        forward = onForward == null ? () -> {
        } : onForward;
        deleteAction = onDelete == null ? () -> {
        } : onDelete;
        recallAction = onRecall == null ? () -> {
        } : onRecall;
        quoteAction = onQuote == null ? () -> {
        } : onQuote;
        forwardButton.setDisable(onForward == null);
        deleteButton.setDisable(onDelete == null);
        recallButton.setDisable(onRecall == null);
        if (quoteButton != null) {
            quoteButton.setDisable(onQuote == null);
        }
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
        double fromX = local.getX() > panel.getLayoutX() + WIDTH / 2 ? 3 : -3;
        double fromY = local.getY() > panel.getLayoutY() + height / 2 ? 4 : -4;
        Motion.pop(panel, fromX, fromY);
    }

    public void hide() {
        panel.setVisible(false);
        panel.setMouseTransparent(true);
    }

    private Button copyItem() {
        return actionItem("复制", () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(payload);
            Clipboard.getSystemClipboard().setContent(content);
            hide();
        });
    }

    private Button multiItem() {
        return actionItem("多选", () -> {
            Runnable action = multi;
            hide();
            action.run();
        });
    }

    private Button actionItem(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("message-menu-copy");
        button.setFocusTraversable(false);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setMinHeight(ROW);
        button.setPrefHeight(ROW);
        button.setMaxHeight(ROW);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> action.run());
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
