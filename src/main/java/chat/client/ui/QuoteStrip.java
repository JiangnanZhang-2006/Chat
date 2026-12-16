package chat.client.ui;

import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import chat.protocol.Quote;

public final class QuoteStrip {
    private QuoteStrip() {
    }

    public static Node node(Quote quote, Runnable onJump) {
        if (quote == null || !quote.present()) {
            return null;
        }
        Label label = new Label(quote.line());
        label.getStyleClass().add("quote-text");
        label.setTextOverrun(OverrunStyle.ELLIPSIS);
        label.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        HBox bar = new HBox(label);
        bar.getStyleClass().add("quote-strip");
        bar.setAlignment(Pos.CENTER_LEFT);
        if (onJump != null) {
            bar.setCursor(Cursor.HAND);
            bar.setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY) {
                    return;
                }
                event.consume();
                onJump.run();
            });
        }
        return bar;
    }
}
