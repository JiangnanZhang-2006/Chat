package qq.client.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import qq.protocol.AvatarColors;

public final class Portrait extends StackPane {
    private final Label badge = new Label();
    private final Region dot = new Region();

    public Portrait(String username, String color, double size) {
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        String letter = " ";
        if (username != null && !username.isEmpty()) {
            letter = username.substring(0, 1);
        }
        Region disc = new Region();
        disc.setMinSize(size, size);
        disc.setPrefSize(size, size);
        disc.setMaxSize(size, size);
        double radius = size / 2;
        disc.setStyle("-fx-background-color: " + AvatarColors.normalize(color)
                + "; -fx-background-radius: " + radius + "px;");
        Label face = new Label(letter);
        face.setStyle("-fx-text-fill: #F2F2F2; -fx-font-size: " + Math.max(12, (int) (size * 0.38)) + "px;");
        StackPane.setAlignment(face, Pos.CENTER);
        badge.setStyle("-fx-background-color: #FF6F61; -fx-text-fill: #FFFFFF; -fx-font-size: 10px;"
                + "-fx-background-radius: 8; -fx-padding: 0 4 0 4;");
        badge.setVisible(false);
        badge.setManaged(false);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        dot.setMinSize(8, 8);
        dot.setPrefSize(8, 8);
        dot.setMaxSize(8, 8);
        paintDot(false);
        StackPane.setAlignment(dot, Pos.BOTTOM_RIGHT);
        getChildren().addAll(disc, face, dot, badge);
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
        paintDot(online);
        dot.setVisible(true);
        dot.setManaged(true);
    }

    public void hideDot() {
        dot.setVisible(false);
        dot.setManaged(false);
    }

    private void paintDot(boolean online) {
        String color = online ? "#F2F2F2" : "#8F8F8F";
        dot.setStyle("-fx-background-radius: 4; -fx-background-color: " + color
                + "; -fx-border-color: #000000; -fx-border-radius: 4; -fx-border-width: 1;");
    }
}
