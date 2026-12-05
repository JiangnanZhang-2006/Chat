package qq.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import qq.protocol.GroupMember;
import qq.protocol.GroupView;

public final class GroupMemberView extends ScrollPane {
    private final TextField name = new TextField();
    private final VBox people = new VBox(8);
    private final Button save = new Button("保存");
    private final Button leave = new Button("退出");
    private final Button disband = new Button("解散");
    private final GroupMemberActions actions;
    private String shownId = "";

    public GroupMemberView(GroupMemberActions actions) {
        this.actions = actions;
        getStyleClass().add("account-page");
        setFitToWidth(true);
        setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        name.getStyleClass().add("lookup-field");
        name.setPromptText("群名");
        save.getStyleClass().add("primary");
        save.setOnAction(event -> actions.rename(name.getText()));
        leave.setOnAction(event -> actions.leave());
        disband.setOnAction(event -> actions.disband());
        Button back = new Button("返回");
        back.setOnAction(event -> actions.back());
        Label title = new Label("成员");
        title.getStyleClass().add("account-title");
        HBox rename = new HBox(8, name, save);
        rename.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        VBox form = new VBox(12, back, title, rename, people, leave, disband);
        form.setPadding(new Insets(16));
        form.setFillWidth(true);
        form.setAlignment(Pos.TOP_LEFT);
        setContent(form);
        setVisible(false);
        setManaged(false);
    }

    public void show(GroupView group, String self) {
        boolean same = group.id().equals(shownId);
        shownId = group.id();
        if (!same || !name.isFocused()) {
            name.setText(group.name());
        }
        boolean manager = !group.disbanded() && ("owner".equals(group.role()) || "admin".equals(group.role()));
        name.setDisable(!manager);
        save.setVisible(manager);
        save.setManaged(manager);
        boolean owner = "owner".equals(group.role());
        leave.setVisible(!group.disbanded() && !owner);
        leave.setManaged(leave.isVisible());
        disband.setVisible(!group.disbanded() && owner);
        disband.setManaged(disband.isVisible());
        people.getChildren().clear();
        for (GroupMember member : group.members()) {
            people.getChildren().add(row(group, member, self));
        }
    }

    private HBox row(GroupView group, GroupMember member, String self) {
        Label label = new Label(member.username() + roleText(member.role()));
        label.getStyleClass().add("row-name");
        HBox line = new HBox(8, label);
        line.setAlignment(Pos.CENTER_LEFT);
        if (group.disbanded() || member.username().equals(self)) {
            return line;
        }
        boolean owner = "owner".equals(group.role());
        boolean admin = "admin".equals(group.role());
        if (owner && !"owner".equals(member.role())) {
            boolean grant = !"admin".equals(member.role());
            Button role = new Button(grant ? "设为管理员" : "取消管理员");
            role.setOnAction(event -> actions.setAdmin(member.username(), grant));
            line.getChildren().add(role);
        }
        if ((owner && !"owner".equals(member.role())) || (admin && "member".equals(member.role()))) {
            Button kick = new Button("移出");
            kick.setOnAction(event -> actions.kick(member.username()));
            line.getChildren().add(kick);
        }
        return line;
    }

    private static String roleText(String role) {
        if ("owner".equals(role)) {
            return "  群主";
        }
        if ("admin".equals(role)) {
            return "  管理员";
        }
        return "";
    }
}

interface GroupMemberActions {
    void back();

    void rename(String name);

    void setAdmin(String username, boolean admin);

    void kick(String username);

    void leave();

    void disband();
}
