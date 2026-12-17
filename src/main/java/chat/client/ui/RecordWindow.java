package chat.client.ui;

import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import chat.protocol.Avatar;
import chat.protocol.Outgoing;
import chat.protocol.PieceQuotes;
import chat.protocol.Quote;
import chat.protocol.Transcript;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public final class RecordWindow {
    public interface Host {
        String selfName();

        boolean friend(String username);

        boolean online(String username);

        String color(String username);

        Avatar avatar(String username);

        void openChat(String username);

        void removeFriend(String username);

        void forward(List<Outgoing> texts, Window owner, Runnable onDone);

        void openNested(Transcript transcript, String pieceQuotes, Window owner);
    }

    private static final String PICK_EACH_ICON = "M4 16C4 9.5 9 6 16 6H19M14 2.2L20 6L14 9.8";
    private static final String PICK_MERGE_ICON = "M4 7.5H15M11.2 3.8L16.5 7.5L11.2 11.2M4 16.5H15M11.2 12.8L16.5 16.5L11.2 20.2";
    private static final String PICK_COPY_ICON = "M10 6H20V16H10ZM6 10H16V20H6Z";
    private static final String PICK_CLOSE_ICON = "M5 5L19 19M19 5L5 19";

    private final Stage stage = new Stage();
    private final Host host;
    private final String quotes;
    private final List<Transcript.Piece> pieces;
    private final Set<String> senders = new HashSet<>();
    private final VBox messageBox = new VBox(12);
    private final MessageMenu menu = new MessageMenu(true);
    private final ProfileCard profile = new ProfileCard();
    private final HBox pickBar = new HBox(36);
    private final Button pickCopy = new Button("复制");
    private final Button pickEach = new Button("逐条转发");
    private final Button pickMerge = new Button("合并转发");
    private final Button pickClose = new Button("×");
    private final Pane marqueePane = new Pane();
    private final Rectangle marquee = new Rectangle();
    private final Map<Integer, HBox> pickRows = new LinkedHashMap<>();
    private final Set<Integer> picked = new HashSet<>();
    private final StackPane shell = new StackPane();
    private ScrollPane scroll;
    private boolean picking;
    private boolean marqueeArmed;
    private boolean marqueeLive;
    private boolean suppressClick;
    private double marqueeX;
    private double marqueeY;

    public RecordWindow(Window owner, Transcript transcript, String pieceQuotes, Host host) {
        this.host = host;
        quotes = pieceQuotes == null ? "" : pieceQuotes;
        pieces = transcript == null ? List.of() : transcript.pieces();
        for (Transcript.Piece piece : pieces) {
            senders.add(piece.username());
        }
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle("聊天记录");
        buildPickBar();
        BorderPane page = new BorderPane();
        page.getStyleClass().add("column");
        scroll = new ScrollPane(messageBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        messageBox.setFillWidth(true);
        messageBox.setPadding(new Insets(16));
        StackPane center = new StackPane(scroll, marqueePane);
        page.setCenter(center);
        page.setBottom(pickBar);
        shell.getChildren().add(page);
        profile.attach(shell);
        marquee.getStyleClass().add("pick-marquee");
        marquee.setMouseTransparent(true);
        marqueePane.getChildren().add(marquee);
        marqueePane.setMouseTransparent(true);
        marqueePane.setVisible(false);
        marqueePane.setManaged(false);
        scroll.addEventFilter(MouseEvent.MOUSE_PRESSED, this::onMarqueePress);
        scroll.addEventFilter(MouseEvent.MOUSE_DRAGGED, this::onMarqueeDrag);
        scroll.addEventFilter(MouseEvent.MOUSE_RELEASED, this::onMarqueeRelease);
        scroll.vvalueProperty().addListener((obs, previous, value) -> {
            menu.hide();
            cancelMarquee();
        });
        stage.setScene(Styles.scene(shell, 760, 640));
        stage.setMinWidth(420);
        stage.setMinHeight(360);
        stage.getScene().addEventFilter(KeyEvent.KEY_PRESSED, this::onEscape);
        render(true);
    }

    public void show() {
        stage.show();
        stage.toFront();
    }

    public void close() {
        stage.close();
    }

    public void setOnHidden(Runnable action) {
        stage.setOnHidden(event -> {
            if (action != null) {
                action.run();
            }
        });
    }

    public void hideProfile(String username) {
        profile.hideIf(username);
    }

    public void repaint() {
        if (stage.isShowing()) {
            render(false);
        }
    }

    private void buildPickBar() {
        stylePick(pickEach, PICK_EACH_ICON);
        stylePick(pickMerge, PICK_MERGE_ICON);
        stylePick(pickCopy, PICK_COPY_ICON);
        pickClose.setGraphic(pickIcon(PICK_CLOSE_ICON));
        pickClose.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        pickClose.getStyleClass().add("pick-close");
        pickClose.setFocusTraversable(false);
        pickClose.setAccessibleText("退出多选");
        pickEach.setOnAction(event -> forward(false));
        pickMerge.setOnAction(event -> forward(true));
        pickCopy.setOnAction(event -> copyPicked());
        pickClose.setOnAction(event -> exitPick());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        pickBar.setAlignment(Pos.CENTER_LEFT);
        pickBar.setPadding(new Insets(12, 16, 16, 16));
        pickBar.getStyleClass().add("compose-box");
        pickBar.getChildren().addAll(pickEach, pickMerge, pickCopy, gap, pickClose);
        pickBar.setVisible(false);
        pickBar.setManaged(false);
    }

    private void render(boolean stick) {
        menu.hide();
        pickRows.clear();
        messageBox.getChildren().clear();
        int headcount = senders.size();
        boolean includesSelf = senders.contains(host.selfName());
        for (int index = 0; index < pieces.size(); index++) {
            messageBox.getChildren().add(row(pieces.get(index), index, headcount, includesSelf));
        }
        joinPicked();
        refreshActions();
        if (stick) {
            javafx.application.Platform.runLater(() -> scroll.setVvalue(1));
        }
    }

    private HBox row(Transcript.Piece piece, int index, int headcount, boolean includesSelf) {
        boolean self = host.selfName().equals(piece.username());
        boolean right = headcount == 2 && includesSelf && self;
        VBox bubble = new VBox(8);
        bubble.getStyleClass().add(self ? "bubble-mine" : "bubble-other");
        bubble.setMaxWidth(280);
        Quote quote = PieceQuotes.at(quotes, index);
        if (piece.kind() == Transcript.Kind.TEXT) {
            TextArea text = selectable(piece.body());
            bubble.getChildren().add(text);
            arm(bubble, () -> selectedOr(text, Quote.above(quote, piece.body())), index);
        } else if (piece.kind() == Transcript.Kind.FILE) {
            bubble.getChildren().add(fileCard(piece.filename()));
            arm(bubble, () -> Quote.above(quote, piece.filename()), index);
        } else {
            bubble.getChildren().add(RecordCard.node(piece.nested(), () -> {
                if (piece.nested() != null) {
                    host.openNested(piece.nested(), PieceQuotes.inner(quotes, index), stage);
                }
            }));
            arm(bubble, () -> Quote.above(quote, Transcript.outdent(piece.body())), index);
        }
        Node strip = QuoteStrip.node(quote, null);
        if (strip != null) {
            bubble.getChildren().add(0, strip);
        }
        Label time = new Label(piece.timeText());
        time.getStyleClass().add("meta");
        VBox block = new VBox(4, bubble, time);
        block.setFillWidth(false);
        block.setAlignment(right ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        HBox line = new HBox(8);
        line.setMaxWidth(Double.MAX_VALUE);
        Portrait portrait = face(piece.username());
        if (right) {
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            line.getChildren().addAll(spacer, block, portrait);
            line.setAlignment(Pos.TOP_RIGHT);
        } else {
            Label name = new Label(piece.username());
            name.getStyleClass().add("peer-name");
            VBox body = new VBox(3, name, block);
            line.getChildren().addAll(portrait, body);
            line.setAlignment(Pos.TOP_LEFT);
        }
        return finishPick(line, index);
    }

    private Portrait face(String username) {
        boolean self = host.selfName().equals(username);
        Portrait portrait = new Portrait(username, host.color(username), host.avatar(username), 32);
        if (self || !host.friend(username)) {
            portrait.hideDot();
        } else {
            portrait.setOnline(host.online(username));
        }
        if (self || host.friend(username)) {
            portrait.setCursor(Cursor.HAND);
            portrait.setOnMouseClicked(event -> {
                if (suppressClick || picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                    return;
                }
                event.consume();
                openProfile(portrait, username);
            });
        }
        return portrait;
    }

    private void openProfile(Node origin, String username) {
        boolean self = host.selfName().equals(username);
        if (!self && !host.friend(username)) {
            return;
        }
        profile.show(origin, username, host.color(username), host.avatar(username), self || host.online(username), self,
                () -> host.openChat(username), () -> host.removeFriend(username));
    }

    private VBox fileCard(String filename) {
        Label name = new Label(filename == null ? "" : filename);
        name.getStyleClass().add("file-name");
        name.setWrapText(true);
        StackPane art = new StackPane();
        art.getStyleClass().add("file-art");
        art.setMinHeight(92);
        Label ext = new Label(extension(filename));
        ext.getStyleClass().add("file-ext");
        art.getChildren().add(ext);
        VBox card = new VBox(8, name, art);
        return card;
    }

    private void arm(Node bubble, Supplier<String> text, int index) {
        bubble.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            event.consume();
            if (picking) {
                return;
            }
            String value = text.get();
            menu.show(bubble, event.getScreenX(), event.getScreenY(), value == null ? "" : value,
                    () -> beginPick(List.of(index)), () -> forwardOne(index));
        });
    }

    private void forwardOne(int index) {
        picked.clear();
        picked.add(index);
        forward(false);
        picked.clear();
    }

    private void forward(boolean merge) {
        List<Outgoing> live = new ArrayList<>();
        if (merge) {
            String text = mergeText();
            if (text != null && !text.isEmpty()) {
                live.add(new Outgoing(text, Quote.NONE, mergePieces()));
            }
        } else {
            live.addAll(eachOutgoing());
        }
        if (live.isEmpty()) {
            return;
        }
        host.forward(live, stage, this::exitPick);
    }

    private List<Outgoing> eachOutgoing() {
        List<Outgoing> texts = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) {
            if (!picked.contains(index)) {
                continue;
            }
            Transcript.Piece piece = pieces.get(index);
            String text = switch (piece.kind()) {
                case FILE -> piece.filename();
                case NESTED -> Transcript.outdent(piece.body());
                case TEXT -> piece.body();
            };
            if (text == null || text.isEmpty()) {
                continue;
            }
            String nested = PieceQuotes.inner(quotes, index);
            texts.add(new Outgoing(text, PieceQuotes.at(quotes, index), nested));
        }
        return texts;
    }

    private String mergePieces() {
        List<PieceQuotes.Entry> entries = new ArrayList<>();
        int next = 0;
        for (int index = 0; index < pieces.size(); index++) {
            if (!picked.contains(index)) {
                continue;
            }
            Quote quote = PieceQuotes.at(quotes, index);
            String inner = PieceQuotes.inner(quotes, index);
            if (quote.present() || (inner != null && !inner.isEmpty())) {
                entries.add(new PieceQuotes.Entry(next, quote, inner));
            }
            next++;
        }
        return PieceQuotes.write(entries);
    }

    private String mergeText() {
        List<String> blocks = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) {
            if (!picked.contains(index)) {
                continue;
            }
            blocks.add(block(pieces.get(index)));
        }
        return String.join("\n\n", blocks);
    }

    private static String block(Transcript.Piece piece) {
        String body = switch (piece.kind()) {
            case FILE -> Transcript.fileLine(piece.filename());
            case NESTED -> piece.body();
            case TEXT -> piece.body() == null ? "" : piece.body();
        };
        return "[" + piece.timeText() + "]" + piece.username() + ":\n" + body;
    }

    private String copyBlock(Transcript.Piece piece, int index) {
        String body = switch (piece.kind()) {
            case FILE -> Transcript.fileLine(piece.filename());
            case NESTED -> piece.body();
            case TEXT -> piece.body() == null ? "" : piece.body();
        };
        return "[" + piece.timeText() + "]" + piece.username() + ":\n" + Quote.above(PieceQuotes.at(quotes, index), body);
    }

    private void copyPicked() {
        if (!picking || picked.isEmpty()) {
            return;
        }
        List<String> blocks = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) {
            if (picked.contains(index)) {
                blocks.add(copyBlock(pieces.get(index), index));
            }
        }
        String text = String.join("\n\n", blocks);
        if (text.isEmpty()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void beginPick(List<Integer> indexes) {
        if (indexes.isEmpty()) {
            return;
        }
        double kept = scroll.getVvalue();
        picking = true;
        picked.clear();
        picked.addAll(indexes);
        menu.hide();
        hideMarquee();
        render(false);
        scroll.setVvalue(kept);
    }

    private void exitPick() {
        if (!picking) {
            return;
        }
        double kept = scroll.getVvalue();
        picking = false;
        picked.clear();
        hideMarquee();
        menu.hide();
        render(false);
        scroll.setVvalue(kept);
    }

    private HBox finishPick(HBox row, int index) {
        StackPane mark = new StackPane();
        mark.getStyleClass().add("pick-mark");
        mark.setTranslateX(6);
        mark.setMinSize(22, 22);
        mark.setPrefSize(22, 22);
        mark.setMaxSize(22, 22);
        SVGPath tick = new SVGPath();
        tick.setContent("M3.4 7.6 L6.6 10.8 L12.8 4.2");
        tick.getStyleClass().add("pick-tick");
        tick.setFill(javafx.scene.paint.Color.TRANSPARENT);
        tick.setStrokeWidth(1.8);
        tick.setScaleX(1.2);
        tick.setScaleY(1.2);
        tick.setMouseTransparent(true);
        mark.getChildren().add(tick);
        boolean on = picked.contains(index);
        tick.setVisible(on);
        if (on) {
            mark.getStyleClass().add("checked");
        }
        StackPane slot = new StackPane(mark);
        slot.setAlignment(Pos.CENTER);
        slot.setMinWidth(22);
        slot.setPrefWidth(22);
        slot.setMaxWidth(22);
        slot.setMaxHeight(Double.MAX_VALUE);
        slot.setVisible(picking);
        slot.setManaged(picking);
        row.setFillHeight(true);
        row.getChildren().add(0, slot);
        row.getStyleClass().add("pick-row");
        if (on) {
            row.getStyleClass().add("picked");
        }
        row.setPickOnBounds(true);
        if (picking) {
            for (Node child : row.getChildren()) {
                if (child != slot) {
                    child.setMouseTransparent(true);
                }
            }
            row.setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                    return;
                }
                event.consume();
                double kept = scroll.getVvalue();
                if (picked.contains(index)) {
                    picked.remove(index);
                } else {
                    picked.add(index);
                }
                render(false);
                javafx.application.Platform.runLater(() -> scroll.setVvalue(kept));
            });
        }
        pickRows.put(index, row);
        return row;
    }

    private void joinPicked() {
        List<Integer> order = new ArrayList<>(pickRows.keySet());
        for (int index = 0; index < order.size(); index++) {
            int current = order.get(index);
            if (!picked.contains(current)) {
                continue;
            }
            HBox row = pickRows.get(current);
            boolean above = index > 0 && picked.contains(order.get(index - 1));
            boolean below = index + 1 < order.size() && picked.contains(order.get(index + 1));
            if (above) {
                row.getStyleClass().add("join-above");
            }
            if (below) {
                row.getStyleClass().add("join-below");
            }
        }
    }

    private void refreshActions() {
        boolean ready = picking && !picked.isEmpty();
        paint(pickEach, ready);
        paint(pickMerge, ready);
        paint(pickCopy, ready);
        if (picking && !pickBar.isVisible()) {
            Motion.enter(pickBar, 0, 6);
        }
        pickBar.setVisible(picking);
        pickBar.setManaged(picking);
    }

    private static void paint(Button button, boolean ready) {
        button.setDisable(!ready);
        if (ready) {
            button.getStyleClass().remove("locked");
        } else if (!button.getStyleClass().contains("locked")) {
            button.getStyleClass().add("locked");
        }
    }

    private void onEscape(KeyEvent event) {
        if (event.isConsumed() || profile.showing() || menu.open()) {
            return;
        }
        if (picking && event.getCode() == KeyCode.C && event.isShortcutDown()) {
            event.consume();
            copyPicked();
            return;
        }
        if (event.getCode() != KeyCode.ESCAPE) {
            return;
        }
        event.consume();
        stage.close();
    }

    private void onMarqueePress(MouseEvent event) {
        if (picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown() || insideChrome(event)) {
            return;
        }
        marqueeArmed = true;
        marqueeLive = false;
        marqueeX = event.getX();
        marqueeY = event.getY();
    }

    private void onMarqueeDrag(MouseEvent event) {
        if (!marqueeArmed) {
            return;
        }
        if (Math.abs(event.getX() - marqueeX) < 4 && Math.abs(event.getY() - marqueeY) < 4) {
            return;
        }
        marqueeLive = true;
        marqueePane.setVisible(true);
        marqueePane.setManaged(true);
        marquee.setX(Math.min(marqueeX, event.getX()));
        marquee.setY(Math.min(marqueeY, event.getY()));
        marquee.setWidth(Math.abs(event.getX() - marqueeX));
        marquee.setHeight(Math.abs(event.getY() - marqueeY));
        event.consume();
    }

    private void onMarqueeRelease(MouseEvent event) {
        if (!marqueeArmed) {
            return;
        }
        boolean live = marqueeLive;
        marqueeArmed = false;
        marqueeLive = false;
        Bounds box = marquee.localToScene(marquee.getBoundsInLocal());
        hideMarquee();
        if (!live) {
            return;
        }
        suppressClick = true;
        javafx.application.Platform.runLater(() -> suppressClick = false);
        List<Integer> hits = new ArrayList<>();
        for (Map.Entry<Integer, HBox> entry : pickRows.entrySet()) {
            HBox row = entry.getValue();
            if (row.getScene() != null && row.localToScene(row.getBoundsInLocal()).intersects(box)) {
                hits.add(entry.getKey());
            }
        }
        if (!hits.isEmpty()) {
            event.consume();
            beginPick(hits);
        }
    }

    private void hideMarquee() {
        marqueePane.setVisible(false);
        marqueePane.setManaged(false);
        marquee.setWidth(0);
        marquee.setHeight(0);
    }

    private void cancelMarquee() {
        marqueeArmed = false;
        hideMarquee();
    }

    private boolean insideChrome(MouseEvent event) {
        if (!(event.getTarget() instanceof Node node)) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            for (String style : current.getStyleClass()) {
                if (style.equals("bubble-mine") || style.equals("bubble-other") || style.equals("button")
                        || style.contains("scroll-bar") || style.equals("thumb") || style.equals("track")
                        || style.equals("increment-button") || style.equals("decrement-button")) {
                    return true;
                }
            }
        }
        return false;
    }

    private TextArea selectable(String body) {
        TextArea area = new TextArea(body == null ? "" : body);
        area.setEditable(false);
        area.setWrapText(true);
        area.setFocusTraversable(false);
        area.setPrefRowCount(1);
        area.setMinWidth(0);
        area.setMaxWidth(Double.MAX_VALUE);
        area.getStyleClass().add("bubble-text");
        Runnable fit = () -> fitBubbleText(area);
        area.widthProperty().addListener((obs, previous, value) -> fit.run());
        area.fontProperty().addListener((obs, previous, value) -> fit.run());
        area.skinProperty().addListener((obs, previous, value) -> fit.run());
        area.focusedProperty().addListener((obs, previous, focused) -> {
            if (!focused) {
                return;
            }
            for (Node node : messageBox.lookupAll(".bubble-text")) {
                if (node instanceof TextArea other && other != area) {
                    other.deselect();
                }
            }
        });
        area.addEventFilter(ScrollEvent.SCROLL, event -> {
            Parent parent = area.getParent();
            if (parent == null) {
                return;
            }
            event.consume();
            parent.fireEvent(event.copyFor(event.getSource(), parent));
        });
        fit.run();
        return area;
    }

    private static String selectedOr(TextArea area, String fallback) {
        String selected = area.getSelectedText();
        if (selected != null && !selected.isEmpty()) {
            return selected;
        }
        return fallback == null ? "" : fallback;
    }

    private static void fitBubbleText(TextArea area) {
        Font font = area.getFont() == null ? Font.font(14) : area.getFont();
        String value = area.getText();
        if (value == null || value.isEmpty()) {
            value = " ";
        }
        Text probe = new Text(value);
        probe.setFont(font);
        double natural = Math.ceil(probe.getLayoutBounds().getWidth());
        double pref = Math.min(256, Math.max(1, natural));
        if (Math.abs(area.getPrefWidth() - pref) > 0.5) {
            area.setPrefWidth(pref);
        }
        double width = area.getWidth() > 1 ? area.getWidth() : pref;
        probe.setWrappingWidth(Math.max(1, width));
        double height = Math.ceil(probe.getLayoutBounds().getHeight());
        Node rendered = area.lookup(".text");
        if (rendered != null && rendered.getLayoutBounds().getHeight() > height) {
            height = Math.ceil(rendered.getLayoutBounds().getHeight());
        }
        if (Math.abs(area.getPrefHeight() - height) > 0.5) {
            area.setMinHeight(height);
            area.setPrefHeight(height);
            area.setMaxHeight(height);
        }
    }

    private static String extension(String filename) {
        if (filename == null) {
            return "FILE";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "FILE";
        }
        String ext = filename.substring(dot + 1).trim();
        if (ext.isEmpty() || ext.length() > 4) {
            return ext.isEmpty() ? "FILE" : ext.substring(0, Math.min(4, ext.length())).toUpperCase(Locale.ROOT);
        }
        return ext.toUpperCase(Locale.ROOT);
    }

    private static void stylePick(Button button, String icon) {
        button.setGraphic(pickIcon(icon));
        button.setContentDisplay(ContentDisplay.TOP);
        button.setGraphicTextGap(6);
        button.setAlignment(Pos.CENTER);
        button.setFocusTraversable(false);
        button.getStyleClass().add("pick-action");
    }

    private static StackPane pickIcon(String content) {
        SVGPath path = new SVGPath();
        path.setContent(content);
        path.getStyleClass().add("pick-icon");
        path.setFill(javafx.scene.paint.Color.TRANSPARENT);
        path.setStrokeWidth(1.6);
        StackPane box = new StackPane(path);
        box.setMinSize(26, 26);
        box.setPrefSize(26, 26);
        box.setMaxSize(26, 26);
        return box;
    }
}
