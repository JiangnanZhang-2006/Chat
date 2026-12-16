package chat.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import chat.protocol.GroupMember;
import chat.protocol.GroupView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class GroupMemberView extends BorderPane {
    private final FlowPane grid = new FlowPane(8, 12);
    private final HBox menuBar = new HBox();
    private static final double NAME_LINE = 16;
    private static final double NAME_ROW = 33;
    private static final double NAME_FIELD_INSET = 5;
    private final HBox nameRow = new HBox(8);
    private final TextField nameField = new TextField();
    private final Button bottom = new Button();
    private final GroupMemberActions actions;
    private GroupView group = new GroupView("", "", "", false, "", 0L, 0, List.of());
    private String self = "";
    private String shownId = "";
    private String shownKey = "";
    private String menuUser = "";
    private boolean removing;
    private boolean editing;
    private boolean committing;

    public GroupMemberView(GroupMemberActions actions) {
        this.actions = actions;
        getStyleClass().add("member-panel");
        setPrefWidth(280);
        setMinWidth(260);
        setMaxWidth(300);
        setMaxHeight(Double.MAX_VALUE);
        setVisible(false);
        setManaged(false);
        grid.setPrefWrapLength(248);
        grid.setRowValignment(VPos.TOP);
        nameField.getStyleClass().add("member-name-field");
        nameField.setFont(Font.font(12));
        nameField.setPadding(new Insets(0, 4, 0, 4));
        nameField.setMinHeight(NAME_LINE);
        nameField.setPrefHeight(NAME_LINE);
        nameField.setMaxHeight(NAME_LINE);
        nameField.textProperty().addListener((value, oldText, text) -> fitNameField());
        nameField.setOnAction(event -> commitName());
        nameField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                cancelEdit();
            }
        });
        nameField.focusedProperty().addListener((value, was, focused) -> {
            if (!focused) {
                commitName();
            }
        });
        bottom.setMaxWidth(Double.MAX_VALUE);
        bottom.setOnAction(event -> onBottom());
        VBox content = new VBox(16, grid, menuBar, nameRow);
        content.setPadding(new Insets(16, 16, 8, 16));
        content.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        setCenter(scroll);
        setBottom(bottom);
        BorderPane.setMargin(bottom, new Insets(8, 16, 16, 16));
    }

    public void show(GroupView group, String self) {
        boolean same = group.id().equals(shownId);
        String key = key(group);
        if (same && key.equals(shownKey)) {
            return;
        }
        if (!same) {
            removing = false;
            menuUser = "";
            editing = false;
        }
        shownId = group.id();
        shownKey = key;
        this.group = group;
        this.self = self == null ? "" : self;
        if (editing && nameField.isFocused()) {
            paintGrid();
            paintMenu();
            paintBottom();
            return;
        }
        editing = false;
        paint();
    }

    private void paint() {
        paintGrid();
        paintMenu();
        paintName();
        paintBottom();
    }

    private void paintGrid() {
        grid.getChildren().clear();
        List<GroupMember> members = new ArrayList<>(group.members());
        members.sort(Comparator.comparingInt((GroupMember member) -> rank(member.role()))
                .thenComparing(GroupMember::username));
        for (GroupMember member : members) {
            grid.getChildren().add(cell(member));
        }
        if (!group.disbanded() && manager()) {
            grid.getChildren().add(tool(true, "添加", false, () -> {
                removing = false;
                menuUser = "";
                actions.invite();
                paintGrid();
                paintMenu();
            }));
            grid.getChildren().add(tool(false, "移出", removing, () -> {
                removing = !removing;
                menuUser = "";
                paintGrid();
                paintMenu();
            }));
        }
    }

    private VBox cell(GroupMember member) {
        Portrait portrait = new Portrait(member.username(), member.color(), member.avatar(), 44);
        portrait.setOnline(member.online());
        StackPane face = new StackPane(portrait);
        face.setMinSize(44, 44);
        face.setPrefSize(44, 44);
        face.setMaxSize(44, 44);
        if (removing && canKick(member)) {
            Button minus = new Button("−");
            minus.getStyleClass().add("member-minus");
            minus.setMinSize(16, 16);
            minus.setPrefSize(16, 16);
            minus.setMaxSize(16, 16);
            minus.setOnAction(event -> askKick(member));
            StackPane.setAlignment(minus, Pos.TOP_LEFT);
            minus.setTranslateX(-6);
            minus.setTranslateY(-6);
            face.getChildren().add(minus);
        } else if (!removing && canSetAdmin(member)) {
            face.setOnMouseClicked(event -> toggleMenu(member.username()));
            face.setCursor(Cursor.HAND);
        }
        Label username = new Label(member.username());
        username.getStyleClass().add("member-person");
        username.setMaxWidth(56);
        username.setTextOverrun(OverrunStyle.ELLIPSIS);
        username.setAlignment(Pos.CENTER);
        VBox box = new VBox(4, face, username);
        box.setAlignment(Pos.TOP_CENTER);
        box.setPrefWidth(56);
        String role = roleText(member.role());
        if (!role.isEmpty()) {
            Label mark = new Label(role);
            mark.getStyleClass().add("member-role");
            mark.setAlignment(Pos.CENTER);
            mark.setMaxWidth(56);
            box.getChildren().add(mark);
        }
        return box;
    }

    private void paintMenu() {
        menuBar.getChildren().clear();
        menuBar.setVisible(false);
        menuBar.setManaged(false);
        if (removing || menuUser.isEmpty()) {
            return;
        }
        GroupMember picked = null;
        for (GroupMember member : group.members()) {
            if (menuUser.equals(member.username())) {
                picked = member;
                break;
            }
        }
        if (picked == null || !canSetAdmin(picked)) {
            menuUser = "";
            return;
        }
        boolean grant = !"admin".equals(picked.role());
        Button menu = new Button((grant ? "设为管理员 " : "取消管理员 ") + picked.username());
        menu.getStyleClass().add("member-menu");
        menu.setMaxWidth(Double.MAX_VALUE);
        GroupMember target = picked;
        menu.setOnAction(event -> {
            menuUser = "";
            paintMenu();
            actions.setAdmin(target.username(), grant);
        });
        menuBar.getChildren().add(menu);
        HBox.setHgrow(menu, Priority.ALWAYS);
        menuBar.setVisible(true);
        menuBar.setManaged(true);
    }

    private VBox tool(boolean plus, String text, boolean selected, Runnable action) {
        StackPane mark = new StackPane(plus ? plusMark() : minusMark());
        mark.setAlignment(Pos.CENTER);
        mark.setMouseTransparent(true);
        Button button = new Button();
        button.setGraphic(mark);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAlignment(Pos.CENTER);
        button.setMinSize(44, 44);
        button.setPrefSize(44, 44);
        button.setMaxSize(44, 44);
        button.getStyleClass().add("member-tool");
        if (selected) {
            button.getStyleClass().add("selected");
        }
        button.setOnAction(event -> action.run());
        Label caption = new Label(text);
        caption.getStyleClass().add("member-person");
        caption.setAlignment(Pos.CENTER);
        caption.setMaxWidth(56);
        caption.setOnMouseClicked(event -> action.run());
        VBox box = new VBox(4, button, caption);
        box.setAlignment(Pos.TOP_CENTER);
        box.setPrefWidth(56);
        return box;
    }

    private static Node plusMark() {
        return new StackPane(toolBar(14, 2), toolBar(2, 14));
    }

    private static Node minusMark() {
        return toolBar(14, 2);
    }

    private static Region toolBar(double width, double height) {
        Region bar = new Region();
        bar.setMinSize(width, height);
        bar.setPrefSize(width, height);
        bar.setMaxSize(width, height);
        bar.getStyleClass().add("member-tool-mark");
        bar.setMouseTransparent(true);
        return bar;
    }

    private Label editIcon() {
        Label icon = new Label("✎");
        icon.getStyleClass().add("member-edit-icon");
        icon.setVisible(false);
        icon.setMouseTransparent(true);
        return icon;
    }

    private void fitNameField() {
        String text = nameField.getText() == null ? "" : nameField.getText();
        Text measure = new Text(text.isEmpty() ? " " : text);
        measure.setFont(Font.font(12));
        double width = Math.ceil(measure.getLayoutBounds().getWidth()) + 12;
        nameField.setPrefWidth(Math.min(140, Math.max(24, width)));
        nameField.setMinWidth(Region.USE_PREF_SIZE);
        nameField.setMaxWidth(140);
    }

    private void paintName() {
        nameRow.getChildren().clear();
        nameRow.setAlignment(Pos.CENTER_LEFT);
        nameRow.getStyleClass().setAll("member-name-row");
        nameRow.setMinHeight(NAME_ROW);
        nameRow.setPrefHeight(NAME_ROW);
        nameRow.setMaxHeight(NAME_ROW);
        Label caption = new Label("群聊名称");
        caption.getStyleClass().add("member-caption");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        caption.setTextOverrun(OverrunStyle.CLIP);
        HBox.setHgrow(caption, Priority.NEVER);
        nameRow.getChildren().add(caption);
        boolean canEdit = !group.disbanded() && manager();
        if (editing && canEdit) {
            nameRow.setCursor(Cursor.DEFAULT);
            nameRow.setOnMouseEntered(null);
            nameRow.setOnMouseExited(null);
            nameRow.setOnMouseClicked(null);
            nameField.setText(group.name());
            fitNameField();
            HBox.setHgrow(nameField, Priority.NEVER);
            Label reserved = editIcon();
            HBox slot = new HBox(6, nameField, reserved);
            slot.setAlignment(Pos.CENTER_RIGHT);
            HBox.setHgrow(slot, Priority.ALWAYS);
            HBox.setMargin(nameField, new Insets(0, -NAME_FIELD_INSET, 0, 0));
            nameRow.getChildren().add(slot);
            javafx.application.Platform.runLater(() -> {
                nameField.requestFocus();
                nameField.selectAll();
            });
            return;
        }
        Label value = new Label(group.name());
        value.getStyleClass().add("member-name-value");
        value.setTextOverrun(OverrunStyle.ELLIPSIS);
        value.setMinHeight(NAME_LINE);
        value.setPrefHeight(NAME_LINE);
        value.setMaxHeight(NAME_LINE);
        value.setMaxWidth(140);
        Label icon = editIcon();
        HBox shown = new HBox(6, value, icon);
        shown.setAlignment(Pos.CENTER_RIGHT);
        HBox.setHgrow(shown, Priority.ALWAYS);
        nameRow.getChildren().add(shown);
        if (!canEdit) {
            nameRow.setCursor(Cursor.DEFAULT);
            nameRow.setOnMouseEntered(null);
            nameRow.setOnMouseExited(null);
            nameRow.setOnMouseClicked(null);
            return;
        }
        nameRow.setCursor(Cursor.HAND);
        nameRow.setOnMouseEntered(event -> icon.setVisible(true));
        nameRow.setOnMouseExited(event -> icon.setVisible(false));
        nameRow.setOnMouseClicked(event -> beginEdit());
    }

    private void paintBottom() {
        bottom.getStyleClass().removeAll("member-danger", "member-ended");
        if (group.disbanded()) {
            bottom.setText("群聊已解散");
            bottom.getStyleClass().add("member-ended");
            bottom.setDisable(true);
            return;
        }
        bottom.setDisable(false);
        bottom.getStyleClass().add("member-danger");
        bottom.setText("owner".equals(group.role()) ? "解散群聊" : "退出群聊");
    }

    private void beginEdit() {
        if (group.disbanded() || !manager()) {
            return;
        }
        editing = true;
        paintName();
    }

    private void cancelEdit() {
        if (!editing) {
            return;
        }
        editing = false;
        paintName();
    }

    private void commitName() {
        if (!editing || committing) {
            return;
        }
        committing = true;
        String text = nameField.getText() == null ? "" : nameField.getText().trim();
        String original = group.name();
        if (text.isEmpty() || text.equals(original)) {
            editing = false;
            committing = false;
            paintName();
            return;
        }
        if (text.codePointCount(0, text.length()) > 32) {
            editing = false;
            committing = false;
            paintName();
            Alerts.show("群名不能超过32字");
            return;
        }
        editing = false;
        committing = false;
        paintName();
        actions.rename(text);
    }

    private void onBottom() {
        if (group.disbanded()) {
            return;
        }
        boolean owner = "owner".equals(group.role());
        String question = owner ? "解散群聊？" : "退出群聊？";
        String action = owner ? "解散" : "退出";
        if (!Confirms.ask(getScene() == null ? null : getScene().getWindow(), question, action)) {
            return;
        }
        if (owner) {
            actions.disband();
        } else {
            actions.leave();
        }
    }

    private void askKick(GroupMember member) {
        if (!Confirms.ask(getScene() == null ? null : getScene().getWindow(), "移出" + member.username() + "？", "移出")) {
            return;
        }
        actions.kick(member.username());
    }

    private void toggleMenu(String username) {
        menuUser = menuUser.equals(username) ? "" : username;
        paintGrid();
        paintMenu();
    }

    private boolean manager() {
        return "owner".equals(group.role()) || "admin".equals(group.role());
    }

    private boolean canKick(GroupMember member) {
        if (group.disbanded() || self.equals(member.username())) {
            return false;
        }
        if ("owner".equals(group.role())) {
            return true;
        }
        return "admin".equals(group.role()) && "member".equals(member.role());
    }

    private boolean canSetAdmin(GroupMember member) {
        return !group.disbanded()
                && "owner".equals(group.role())
                && !self.equals(member.username())
                && !"owner".equals(member.role());
    }

    private static int rank(String role) {
        if ("owner".equals(role)) {
            return 0;
        }
        if ("admin".equals(role)) {
            return 1;
        }
        return 2;
    }

    private static String roleText(String role) {
        if ("owner".equals(role)) {
            return "群主";
        }
        if ("admin".equals(role)) {
            return "管理员";
        }
        return "";
    }

    private static String key(GroupView group) {
        StringBuilder builder = new StringBuilder();
        builder.append(group.name()).append('|').append(group.role()).append('|').append(group.disbanded());
        for (GroupMember member : group.members()) {
            builder.append('|').append(member.username()).append(':').append(member.role());
        }
        return builder.toString();
    }
}

interface GroupMemberActions {
    void invite();

    void rename(String name);

    void setAdmin(String username, boolean admin);

    void kick(String username);

    void leave();

    void disband();
}
