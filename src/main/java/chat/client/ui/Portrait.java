package chat.client.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import chat.protocol.Avatar;
import chat.protocol.AvatarColors;

public final class Portrait extends StackPane {
    private final Label badge = new Label();
    private final Region dot = new Region();

    public Portrait(String username, String color, Avatar avatar, double size) {
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        if (!placeImage(avatar, size)) {
            placeLetter(username, color, size);
        }
        badge.getStyleClass().add("count-badge");
        badge.setVisible(false);
        badge.setManaged(false);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        dot.getStyleClass().addAll("presence", "off");
        dot.setMinSize(8, 8);
        dot.setPrefSize(8, 8);
        dot.setMaxSize(8, 8);
        StackPane.setAlignment(dot, Pos.BOTTOM_RIGHT);
        getChildren().addAll(dot, badge);
    }

    public void setUnread(int count) {
        if (count <= 0) {
            badge.setVisible(false);
            badge.setManaged(false);
            return;
        }
        badge.setText(count > 99 ? "99+" : Integer.toString(count));
        badge.setVisible(true);
        badge.setManaged(true);
    }

    public void setOnline(boolean online) {
        dot.getStyleClass().removeAll("on", "off");
        dot.getStyleClass().add(online ? "on" : "off");
        dot.setVisible(true);
        dot.setManaged(true);
    }

    public void hideDot() {
        dot.setVisible(false);
        dot.setManaged(false);
    }

    private boolean placeImage(Avatar avatar, double size) {
        Image image = Avatars.image(avatar);
        if (image == null) {
            return false;
        }
        double width = image.getWidth();
        double height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        if (width <= height) {
            view.setFitWidth(size);
        } else {
            view.setFitHeight(size);
        }
        StackPane frame = new StackPane(view);
        frame.setMinSize(size, size);
        frame.setPrefSize(size, size);
        frame.setMaxSize(size, size);
        frame.setClip(new Circle(size / 2.0, size / 2.0, size / 2.0));
        getChildren().add(frame);
        return true;
    }

    private void placeLetter(String username, String color, double size) {
        String letter = " ";
        if (username != null && !username.isEmpty()) {
            letter = username.substring(0, 1);
        }
        Region disc = new Region();
        disc.setMinSize(size, size);
        disc.setPrefSize(size, size);
        disc.setMaxSize(size, size);
        double radius = size / 2.0;
        disc.setStyle("-fx-background-color: " + AvatarColors.normalize(color)
                + "; -fx-background-radius: " + radius + "px;");
        Label face = new Label(letter);
        face.setStyle("-fx-text-fill: #F2F2F2; -fx-font-size: " + Math.max(12, (int) (size * 0.38)) + "px;");
        StackPane.setAlignment(face, Pos.CENTER);
        getChildren().addAll(disc, face);
    }
}
