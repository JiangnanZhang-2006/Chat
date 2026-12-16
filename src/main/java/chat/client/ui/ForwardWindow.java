package chat.client.ui;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import chat.protocol.Avatar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class ForwardWindow {
    public record Face(String name, String color, Avatar avatar) {
    }

    public record Target(boolean group, String id, String label, String color, Avatar avatar, boolean online,
                         List<Face> faces) {
    }

    private Stage stage;
    private Window owner;
    private final VBox list = new VBox(2);
    private final TextField search = new TextField();
    private final Button send = new Button("发送");
    private final Label emptyHint = new Label("没有可转发的会话");
    private final List<Row> rows = new ArrayList<>();
    private Region split;
    private Consumer<List<Target>> onSend = chosen -> {
    };

    public void show(Window nextOwner, List<Target> targets, Consumer<List<Target>> sendTo) {
        onSend = sendTo == null ? chosen -> {
        } : sendTo;
        if (stage != null && owner != nextOwner) {
            stage.close();
            stage = null;
        }
        owner = nextOwner;
        if (stage == null) {
            stage = new Stage();
            if (owner != null) {
                stage.initOwner(owner);
            }
            stage.initModality(Modality.WINDOW_MODAL);
            stage.setTitle("转发");
            search.setPromptText("搜索");
            search.getStyleClass().add("lookup-field");
            search.textProperty().addListener((value, oldText, text) -> applyFilter());
            list.setFillWidth(true);
            emptyHint.getStyleClass().add("add-hint");
            ScrollPane scroll = new ScrollPane(list);
            scroll.setFitToWidth(true);
            scroll.getStyleClass().add("thread-scroll");
            OverlayScroll.install(scroll);
            VBox.setVgrow(scroll, Priority.ALWAYS);
            send.getStyleClass().addAll("primary", "forward-send");
            send.setMaxWidth(Double.MAX_VALUE);
            send.setOnAction(event -> submit());
            VBox root = new VBox(12, search, scroll, send);
            root.setPadding(new Insets(16));
            root.getStyleClass().add("add-window");
            stage.setScene(Styles.scene(root, 360, 520));
            stage.setMinWidth(300);
            stage.setMinHeight(360);
        }
        rows.clear();
        list.getChildren().clear();
        split = null;
        search.clear();
        List<Target> ordered = new ArrayList<>();
        if (targets != null) {
            ordered.addAll(targets);
        }
        ordered.sort(Comparator.comparing(Target::group).reversed()
                .thenComparing(Target::label, Comparator.nullsFirst(String::compareTo)));
        boolean sawGroup = false;
        for (Target target : ordered) {
            if (sawGroup && !target.group() && split == null) {
                split = new Region();
                split.getStyleClass().add("list-split");
                split.setMinHeight(1);
                split.setPrefHeight(1);
                split.setMaxHeight(1);
                split.setMaxWidth(Double.MAX_VALUE);
                list.getChildren().add(split);
            }
            if (target.group()) {
                sawGroup = true;
            }
            Row row = row(target);
            rows.add(row);
            list.getChildren().add(row.button);
        }
        list.getChildren().add(emptyHint);
        refreshSend();
        applyFilter();
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.toFront();
    }

    private Row row(Target target) {
        String label = target.label() == null ? "" : target.label();
        StackPane mark = new StackPane();
        mark.getStyleClass().add("pick-mark");
        mark.setMinSize(22, 22);
        mark.setPrefSize(22, 22);
        mark.setMaxSize(22, 22);
        SVGPath tick = new SVGPath();
        tick.setContent("M3.4 7.6 L6.6 10.8 L12.8 4.2");
        tick.getStyleClass().add("pick-tick");
        tick.setFill(Color.TRANSPARENT);
        tick.setStrokeWidth(1.8);
        tick.setScaleX(1.2);
        tick.setScaleY(1.2);
        tick.setMouseTransparent(true);
        tick.setVisible(false);
        mark.getChildren().add(tick);
        Avatar avatar = target.avatar() == null ? Avatar.NONE : target.avatar();
        Node face;
        if (target.group()) {
            face = stack(target.faces());
        } else {
            Portrait portrait = new Portrait(label, target.color(), avatar, 36);
            portrait.setOnline(target.online());
            face = portrait;
        }
        Label name = new Label(label);
        name.getStyleClass().add("row-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMinWidth(0);
        Label kind = new Label(target.group() ? "群聊" : "好友");
        kind.getStyleClass().add("forward-kind");
        VBox text = new VBox(2, name, kind);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox graphic = new HBox(10, mark, face, text);
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button();
        button.setGraphic(graphic);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setFocusTraversable(false);
        button.getStyleClass().add("forward-row");
        name.maxWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(48, button.getWidth() - 150), button.widthProperty()));
        Row row = new Row(target, button, mark, tick);
        button.setOnAction(event -> toggle(row));
        return row;
    }

    private static Node stack(List<Face> faces) {
        List<Face> members = faces == null ? List.of() : faces;
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER_LEFT);
        int count = members.size();
        int shown = count > 2 ? 2 : count;
        double size = 22;
        for (int index = 0; index < shown; index++) {
            Face face = members.get(index);
            Avatar avatar = face.avatar() == null ? Avatar.NONE : face.avatar();
            Portrait portrait = new Portrait(face.name(), face.color(), avatar, size);
            portrait.hideDot();
            if (index > 0) {
                HBox.setMargin(portrait, new Insets(0, 0, 0, -8));
            }
            row.getChildren().add(portrait);
        }
        if (count > shown) {
            Label text = new Label(count - shown > 99 ? "99+" : "+" + (count - shown));
            text.getStyleClass().add("face-more-text");
            StackPane circle = new StackPane(text);
            circle.getStyleClass().add("face-more");
            circle.setMinSize(size, size);
            circle.setPrefSize(size, size);
            circle.setMaxSize(size, size);
            HBox.setMargin(circle, new Insets(0, 0, 0, -8));
            row.getChildren().add(circle);
        }
        if (row.getChildren().isEmpty()) {
            Portrait portrait = new Portrait("", "#3D5A80", Avatar.NONE, size);
            portrait.hideDot();
            return faceSlot(portrait);
        }
        hug(row);
        return faceSlot(row);
    }

    private static StackPane faceSlot(Node content) {
        StackPane slot = new StackPane(content);
        slot.setAlignment(Pos.CENTER);
        slot.setMinSize(50, 36);
        slot.setPrefSize(50, 36);
        slot.setMaxSize(50, 36);
        return slot;
    }

    private static void hug(Region node) {
        double width = Math.max(node.prefWidth(-1), node.minWidth(-1));
        double height = Math.max(node.prefHeight(-1), node.minHeight(-1));
        node.setMinSize(width, height);
        node.setPrefSize(width, height);
        node.setMaxSize(width, height);
    }

    private void toggle(Row row) {
        row.selected = !row.selected;
        row.tick.setVisible(row.selected);
        if (row.selected) {
            if (!row.mark.getStyleClass().contains("checked")) {
                row.mark.getStyleClass().add("checked");
            }
            if (!row.button.getStyleClass().contains("selected")) {
                row.button.getStyleClass().add("selected");
            }
        } else {
            row.mark.getStyleClass().remove("checked");
            row.button.getStyleClass().remove("selected");
        }
        refreshSend();
    }

    private void applyFilter() {
        String needle = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        for (Row row : rows) {
            String label = row.target.label() == null ? "" : row.target.label().toLowerCase(Locale.ROOT);
            boolean show = needle.isEmpty() || label.contains(needle);
            row.button.setVisible(show);
            row.button.setManaged(show);
        }
        boolean any = false;
        boolean groupShown = false;
        boolean friendShown = false;
        for (Row row : rows) {
            if (!row.button.isVisible()) {
                continue;
            }
            any = true;
            if (row.target.group()) {
                groupShown = true;
            } else {
                friendShown = true;
            }
        }
        if (split != null) {
            boolean showSplit = groupShown && friendShown;
            split.setVisible(showSplit);
            split.setManaged(showSplit);
        }
        emptyHint.setText(rows.isEmpty() ? "没有可转发的会话" : "没有匹配的会话");
        emptyHint.setVisible(!any);
        emptyHint.setManaged(!any);
    }

    private void refreshSend() {
        int count = 0;
        for (Row row : rows) {
            if (row.selected) {
                count++;
            }
        }
        send.setDisable(count == 0);
        send.setText(count == 0 ? "发送" : "发送（" + count + "）");
    }

    private void submit() {
        List<Target> chosen = new ArrayList<>();
        for (Row row : rows) {
            if (row.selected) {
                chosen.add(row.target);
            }
        }
        if (chosen.isEmpty()) {
            return;
        }
        Consumer<List<Target>> action = onSend;
        stage.close();
        action.accept(chosen);
    }

    private static final class Row {
        private final Target target;
        private final Button button;
        private final StackPane mark;
        private final SVGPath tick;
        private boolean selected;

        private Row(Target target, Button button, StackPane mark, SVGPath tick) {
            this.target = target;
            this.button = button;
            this.mark = mark;
            this.tick = tick;
        }
    }
}
