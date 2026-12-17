package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import chat.protocol.Avatar;

public final class ProfileCard {
    private final StackPane layer = new StackPane();
    private final VBox card = new VBox(12);
    private final Label status = new Label();
    private String username = "";
    private boolean showing;
    private boolean confirming;

    public ProfileCard() {
        layer.getStyleClass().add("profile-layer");
        layer.setVisible(false);
        layer.setManaged(false);
        layer.setPickOnBounds(true);
        layer.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        card.getStyleClass().add("profile-card");
        card.setAlignment(Pos.CENTER);
        card.setMaxSize(VBox.USE_PREF_SIZE, VBox.USE_PREF_SIZE);
        card.setPadding(new Insets(24, 28, 24, 28));
        layer.getChildren().add(card);
        StackPane.setAlignment(card, Pos.CENTER);
        layer.addEventFilter(MouseEvent.MOUSE_CLICKED, this::onLayerClick);
        layer.sceneProperty().addListener((obs, previous, scene) -> {
            if (previous != null) {
                previous.removeEventFilter(KeyEvent.KEY_PRESSED, this::onEscape);
            }
            if (scene != null) {
                scene.addEventFilter(KeyEvent.KEY_PRESSED, this::onEscape);
            }
        });
    }

    public void attach(StackPane shell) {
        if (shell == null || layer.getParent() == shell) {
            return;
        }
        if (layer.getParent() instanceof javafx.scene.layout.Pane parent) {
            parent.getChildren().remove(layer);
        }
        shell.getChildren().add(layer);
    }

    public void show(Node origin, String name, String color, Avatar avatar, boolean online, boolean self,
                     Runnable onMessage, Runnable onDelete) {
        username = name == null ? "" : name;
        card.getChildren().clear();
        Portrait portrait = new Portrait(username, color, avatar, 72);
        if (self) {
            portrait.hideDot();
        } else {
            portrait.setOnline(online);
        }
        Label title = new Label(username);
        title.getStyleClass().add("contact-name");
        status.getStyleClass().add("thread-status");
        status.setText(online || self ? "在线" : "离线");
        card.getChildren().addAll(portrait, title, status);
        if (!self) {
            Button message = new Button("发消息");
            message.getStyleClass().add("primary");
            message.setOnAction(event -> {
                hide();
                if (onMessage != null) {
                    onMessage.run();
                }
            });
            Button remove = new Button("删除好友");
            remove.setOnAction(event -> {
                confirming = true;
                boolean accepted = Confirms.ask(layer.getScene() == null ? null : layer.getScene().getWindow(),
                        "删除好友？", "删除");
                confirming = false;
                if (!accepted) {
                    return;
                }
                hide();
                if (onDelete != null) {
                    onDelete.run();
                }
            });
            HBox actions = new HBox(8, message, remove);
            actions.setAlignment(Pos.CENTER);
            card.getChildren().add(actions);
        }
        showing = true;
        layer.setVisible(true);
        layer.setManaged(true);
        layer.toFront();
        var bounds = origin.localToScene(origin.getBoundsInLocal());
        Point2D direction = new Point2D(bounds.getCenterX() - origin.getScene().getWidth() / 2,
                bounds.getCenterY() - origin.getScene().getHeight() / 2).normalize();
        Motion.pop(card, 10 * direction.getX(), 10 * direction.getY());
    }

    public void refreshOnline(String name, boolean online) {
        if (!showing || name == null || !name.equals(username)) {
            return;
        }
        status.setText(online ? "在线" : "离线");
    }

    public void hideIf(String name) {
        if (name != null && name.equals(username)) {
            hide();
        }
    }

    public void hide() {
        showing = false;
        layer.setVisible(false);
        layer.setManaged(false);
    }

    public boolean showing() {
        return showing;
    }

    private void onLayerClick(MouseEvent event) {
        if (!showing || confirming) {
            return;
        }
        if (event.getTarget() instanceof Node node && inside(node, card)) {
            return;
        }
        event.consume();
        hide();
    }

    private void onEscape(KeyEvent event) {
        if (!showing || confirming || event.isConsumed() || event.getCode() != KeyCode.ESCAPE) {
            return;
        }
        event.consume();
        hide();
    }

    private static boolean inside(Node node, Node parent) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == parent) {
                return true;
            }
        }
        return false;
    }
}
