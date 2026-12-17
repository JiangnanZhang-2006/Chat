package chat.client.ui;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import chat.client.FileNames;
import chat.client.TimeText;
import chat.client.update.DesktopUpdates;
import chat.protocol.Avatar;
import chat.protocol.AvatarColors;
import chat.protocol.ChatRecord;
import chat.protocol.ChatTexts;
import chat.protocol.GroupLine;
import chat.protocol.GroupMember;
import chat.protocol.GroupView;
import chat.protocol.HistoryPage;
import chat.protocol.Outgoing;
import chat.protocol.PersonView;
import chat.protocol.PieceQuotes;
import chat.protocol.Quote;
import chat.protocol.SessionView;
import chat.protocol.Transcript;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Supplier;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MainView {
    private static final int CACHED_THREADS = 16;
    private static final int MAX_LOADED_ROWS = 100;
    private static final Comparator<GroupLine> GROUP_ORDER =
            Comparator.comparingLong(GroupLine::time).thenComparing(GroupLine::id);
    private final ShellActions actions;
    private final String self;
    private final Map<String, Person> people = new LinkedHashMap<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final List<Item> items = new ArrayList<>();
    private final List<GroupLine> groupItems = new ArrayList<>();
    private final Map<String, VBox> arrivingMessages = new HashMap<>();
    private final Map<String, CachedThread> historyCache = new LinkedHashMap<>(16, 0.75f, true);
    private final Label historyStatus = new Label();
    private final Button historyAction = new Button("回到最新");
    private final Timeline historyTimer = new Timeline(
            new KeyFrame(Duration.millis(200), event -> showHistoryProgress()),
            new KeyFrame(Duration.seconds(12), event -> historyTimedOut()));
    private long historyTicket;
    private long historyLayout;
    private boolean historyOlder;
    private boolean historyNewer;
    private boolean historyLoaded;
    private boolean historyLayoutPending;
    private boolean historyAutoFill;
    private String historyJump = "";
    private ViewAnchor scheduledAnchor = ViewAnchor.BOTTOM;
    private PendingPage pendingPage;
    private PendingPage failedPage;

    private record ViewAnchor(String id, double offset, boolean bottom) {
        private static final ViewAnchor BOTTOM = new ViewAnchor("", 0, true);
    }

    private record CachedThread(List<Item> messages, List<GroupLine> lines, ViewAnchor anchor,
                                boolean older, boolean newer) {}

    private record PendingPage(HistoryPage.Request request, boolean locate, boolean fill,
                               Map<String, ChatRecord> privateBefore, Map<String, GroupLine> groupBefore) {}
    private final TextField search = new TextField();
    private final Button addFriends = new Button("添加朋友");
    private final Button startGroup = new Button("发起群聊");
    private final TextArea input = new TextArea();
    private final Button fileButton = new Button();
    private final Button send = new Button("发送");
    private final VBox composeBox = new VBox();
    private final HBox quoteBar = new HBox(8);
    private final Label quoteLabel = new Label();
    private final Button quoteClose = new Button("×");
    private Quote pendingQuote = Quote.NONE;
    private String composerChat = "";
    private final Map<String, String> drafts = new HashMap<>();
    private final StackPane composeSlot = new StackPane();
    private final Button membersButton = new Button("···");
    private final Button deleteGroup = new Button("删除群");
    private final Label endedNotice = new Label("群已解散");
    private final VBox endedBar = new VBox(8);
    private final VBox listBox = new VBox(4);
    private final VBox messageBox = new VBox(12);
    private final MessageMenu messageMenu = new MessageMenu();
    private final HBox pickBar = new HBox(36);
    private final Button pickCopy = new Button("复制");
    private final Button pickEach = new Button("逐条转发");
    private final Button pickMerge = new Button("合并转发");
    private final Button pickDelete = new Button("删除");
    private final Button pickRecall = new Button("撤回");
    private final Button pickClose = new Button("×");
    private final Set<String> recallIfAck = new HashSet<>();
    private final Set<String> deleteIfAck = new HashSet<>();
    private final Pane marqueePane = new Pane();
    private final Rectangle marquee = new Rectangle();
    private final Rectangle marqueeClip = new Rectangle();
    private final Map<String, HBox> pickRows = new LinkedHashMap<>();
    private final Set<String> picked = new HashSet<>();
    private boolean picking;
    private boolean marqueeArmed;
    private boolean marqueeLive;
    private boolean suppressClick;
    private double marqueeX;
    private double marqueeY;
    private HBox chatRow;
    private StackPane shell;
    private final VBox contactPane = new VBox(12);
    private final ProfileCard profileCard = new ProfileCard();
    private ForwardWindow forwardWindow;
    private final List<RecordWindow> records = new ArrayList<>();
    private final Map<String, ForwardShot> forwardPending = new LinkedHashMap<>();
    private final Set<String> forwardAlerted = new HashSet<>();
    private int forwardOk;
    private Runnable forwardDone;
    private List<Outgoing> forwardTexts = List.of();
    private String contactName = "";
    private static final double FACE_SIZE = 22;
    private static final double FACE_OVERLAP = 8;
    private static final double FACE_SLOT = FACE_SIZE + 2 * (FACE_SIZE - FACE_OVERLAP);
    private static final double ROW_INSET = 10;
    private static final double LIST_SLOT = ROW_INSET + FACE_SLOT;
    private static final double FACE_HEIGHT = 40;
    private final StackPane headerFaces = new StackPane();
    private final Label headerName = new Label();
    private final Label headerStatus = new Label();
    private final Label empty = new Label("选择一个会话");
    private final HBox composer = new HBox(8);
    private final BorderPane thread = new BorderPane();
    private final StackPane threadCenter = new StackPane();
    private static final String ADD_ICON = "M6.2 7.5a2.1 2.1 0 1 0 0-4.2 2.1 2.1 0 0 0 0 4.2zM2.6 14.8c.45-2.2 2-3.5 3.6-3.5 1.1 0 2 .4 2.7 1M12.3 8.2h4.4M14.5 6v4.4";
    private static final String CHAT_ICON = "M3.2 5.4h11.4c1 0 1.8.8 1.8 1.8v5.2c0 1-.8 1.8-1.8 1.8H8.4L4.8 17.6v-3.4H3.2c-1 0-1.8-.8-1.8-1.8V7.2c0-1 .8-1.8 1.8-1.8z";
    private static final String CONTACTS_ICON = "M10 9.3a2.6 2.6 0 1 0 0-5.2 2.6 2.6 0 0 0 0 5.2zM4.6 16.6c.5-2.4 2.3-3.7 5.4-3.7s4.9 1.3 5.4 3.7";
    private static final String FOLDER_ICON = "M2.2 7.2h4.4l1.4-2h7.6c.7 0 1.2.5 1.2 1.2v8.2c0 .7-.5 1.2-1.2 1.2H3.4c-.7 0-1.2-.5-1.2-1.2V7.2z";
    private static final String PICK_EACH_ICON = "M4 16C4 9.5 9 6 16 6H19M14 2.2L20 6L14 9.8";
    private static final String PICK_MERGE_ICON = "M4 7.5H15M11.2 3.8L16.5 7.5L11.2 11.2M4 16.5H15M11.2 12.8L16.5 16.5L11.2 20.2";
    private static final String PICK_COPY_ICON = "M10 6H20V16H10ZM6 10H16V20H6Z";
    private static final String PICK_DELETE_ICON = "M5 7h14M9 7V4.5h6V7M8.5 7l.8 12h5.4l.8-12";
    private static final String PICK_RECALL_ICON = "M6 8H3V5M4 8.5A7.5 7.5 0 1 0 6 6";
    private static final String PICK_CLOSE_ICON = "M5 5L19 19M19 5L5 19";

    private final Button chatButton = new Button();
    private final Button contactsButton = new Button();
    private final Label chatBadge = new Label();
    private final Label contactsBadge = new Label();
    private final VBox railBox = new VBox(16);
    private final UserBar userBar;
    private final AccountView accountView;
    private final GroupMemberView memberView;
    private String selfColor;
    private Avatar selfAvatar = Avatar.NONE;
    private String selected = "";
    private String selectedGroup = "";
    private boolean contacts;
    private boolean accountOpen;
    private boolean membersOpen;

    public MainView(ShellActions actions, String self, String selfColor) {
        this.actions = actions;
        this.self = self == null ? "" : self;
        this.selfColor = AvatarColors.normalize(selfColor);
        search.setPromptText("搜索");
        search.textProperty().addListener((value, oldText, text) -> renderLists());
        addFriends.setGraphic(addIcon());
        addFriends.setContentDisplay(ContentDisplay.LEFT);
        addFriends.setGraphicTextGap(6);
        addFriends.setAlignment(Pos.CENTER);
        addFriends.setMaxWidth(Double.MAX_VALUE);
        addFriends.getStyleClass().add("add-friend");
        addFriends.setOnAction(event -> actions.showAddFriend());
        addFriends.setVisible(false);
        addFriends.setManaged(false);
        startGroup.setMaxWidth(Double.MAX_VALUE);
        startGroup.getStyleClass().add("group-start");
        startGroup.setOnAction(event -> actions.showCreateGroup());
        startGroup.setVisible(false);
        startGroup.setManaged(false);
        input.setPromptText("输入消息");
        input.setWrapText(true);
        input.setPrefRowCount(4);
        input.getStyleClass().add("compose-input");
        OverlayScroll.installText(input);
        input.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER || event.isShiftDown()) {
                return;
            }
            event.consume();
            submitText();
        });
        input.textProperty().addListener((value, oldText, text) -> refreshSend());
        fileButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        fileButton.getStyleClass().add("compose-tool");
        fileButton.setAccessibleText("文件");
        fileButton.setFocusTraversable(false);
        fileButton.setOnAction(event -> onFileButton());
        send.getStyleClass().add("send");
        send.setOnAction(event -> submitText());
        send.setFocusTraversable(false);
        refreshSend();
        Region toolGap = new Region();
        HBox.setHgrow(toolGap, Priority.ALWAYS);
        HBox composeTools = new HBox(fileButton, toolGap, send);
        composeTools.getStyleClass().add("compose-tools");
        composeBox.getStyleClass().add("compose-box");
        quoteLabel.getStyleClass().add("quote-text");
        quoteLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
        quoteLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(quoteLabel, Priority.ALWAYS);
        quoteClose.getStyleClass().add("quote-close");
        quoteClose.setFocusTraversable(false);
        quoteClose.setOnAction(event -> {
            pendingQuote = Quote.NONE;
            paintQuoteBar();
        });
        quoteBar.getStyleClass().add("quote-strip");
        quoteBar.setAlignment(Pos.CENTER_LEFT);
        quoteBar.getChildren().addAll(quoteLabel, quoteClose);
        quoteBar.setVisible(false);
        quoteBar.setManaged(false);
        composeBox.getChildren().addAll(quoteBar, input, composeTools);
        VBox.setVgrow(input, Priority.ALWAYS);
        membersButton.setAccessibleText("成员");
        membersButton.setOnAction(event -> {
            if (membersOpen) {
                closeMembers();
            } else {
                showMembers();
            }
        });
        deleteGroup.setOnAction(event -> actions.hideGroup(selectedGroup));
        endedNotice.getStyleClass().add("system-line");
        endedNotice.setMinWidth(Region.USE_PREF_SIZE);
        endedNotice.setMaxWidth(Region.USE_PREF_SIZE);
        Region endedLeft = endedRule();
        Region endedRight = endedRule();
        HBox endedLeftSlot = new HBox(endedLeft);
        HBox endedRightSlot = new HBox(endedRight);
        endedLeftSlot.setAlignment(Pos.CENTER_RIGHT);
        endedRightSlot.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(endedLeftSlot, Priority.ALWAYS);
        HBox.setHgrow(endedRightSlot, Priority.ALWAYS);
        endedLeft.prefWidthProperty().bind(endedLeftSlot.widthProperty().divide(3));
        endedLeft.maxWidthProperty().bind(endedLeftSlot.widthProperty().divide(3));
        endedRight.prefWidthProperty().bind(endedRightSlot.widthProperty().divide(3));
        endedRight.maxWidthProperty().bind(endedRightSlot.widthProperty().divide(3));
        HBox endedRow = new HBox(10, endedLeftSlot, endedNotice, endedRightSlot);
        endedRow.setAlignment(Pos.CENTER);
        endedRow.setMaxWidth(Double.MAX_VALUE);
        endedBar.setAlignment(Pos.CENTER);
        endedBar.setFillWidth(true);
        endedBar.setMaxWidth(Double.MAX_VALUE);
        endedBar.getChildren().addAll(endedRow, deleteGroup);
        endedBar.setVisible(false);
        endedBar.setManaged(false);
        chatButton.setGraphic(railIcon(CHAT_ICON));
        contactsButton.setGraphic(railIcon(CONTACTS_ICON));
        chatButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        contactsButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        chatButton.setAccessibleText("消息");
        contactsButton.setAccessibleText("联系人");
        chatButton.getStyleClass().add("rail-button");
        contactsButton.getStyleClass().add("rail-button");
        chatButton.setOnAction(event -> {
            contacts = false;
            leaveAccount();
            markVisibleRead();
            renderRail();
            renderLists();
            renderSurface();
        });
        contactsButton.setOnAction(event -> {
            contacts = true;
            leaveAccount();
            closeMembers();
            renderRail();
            renderLists();
            renderSurface();
        });
        styleBadge(chatBadge);
        styleBadge(contactsBadge);
        empty.getStyleClass().add("empty-hint");
        headerName.getStyleClass().add("thread-title");
        headerStatus.getStyleClass().add("thread-status");
        stylePick(pickEach, PICK_EACH_ICON);
        stylePick(pickMerge, PICK_MERGE_ICON);
        stylePick(pickCopy, PICK_COPY_ICON);
        stylePick(pickDelete, PICK_DELETE_ICON);
        stylePick(pickRecall, PICK_RECALL_ICON);
        pickEach.getStyleClass().add("locked");
        pickMerge.getStyleClass().add("locked");
        pickDelete.getStyleClass().add("locked");
        pickRecall.getStyleClass().add("locked");
        pickEach.setDisable(true);
        pickMerge.setDisable(true);
        pickDelete.setDisable(true);
        pickRecall.setDisable(true);
        pickEach.setOnAction(event -> forwardEach());
        pickMerge.setOnAction(event -> forwardMerge());
        pickDelete.setOnAction(event -> confirmDelete(pickedIds()));
        pickRecall.setOnAction(event -> confirmRecall(pickedIds()));
        pickClose.setGraphic(pickIcon(PICK_CLOSE_ICON));
        pickClose.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        pickClose.getStyleClass().add("pick-close");
        pickClose.setFocusTraversable(false);
        pickClose.setAccessibleText("退出多选");
        pickCopy.setOnAction(event -> copyPicked());
        pickClose.setOnAction(event -> exitPick());
        Region pickGap = new Region();
        HBox.setHgrow(pickGap, Priority.ALWAYS);
        pickBar.setAlignment(Pos.CENTER_LEFT);
        pickBar.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        pickBar.getStyleClass().add("compose-box");
        pickBar.getChildren().addAll(pickEach, pickMerge, pickCopy, pickDelete, pickRecall, pickGap, pickClose);
        pickBar.setVisible(false);
        pickBar.setManaged(false);
        composeBox.setMaxWidth(Double.MAX_VALUE);
        composeSlot.getChildren().addAll(composeBox, pickBar);
        composeSlot.setMaxWidth(Double.MAX_VALUE);
        marquee.getStyleClass().add("pick-marquee");
        marquee.setMouseTransparent(true);
        marquee.setManaged(false);
        marqueePane.getChildren().add(marquee);
        marqueePane.setMouseTransparent(true);
        marqueePane.setPickOnBounds(false);
        marqueePane.setVisible(false);
        marqueePane.setManaged(false);
        marqueeClip.widthProperty().bind(threadCenter.widthProperty());
        marqueeClip.heightProperty().bind(threadCenter.heightProperty());
        marqueePane.setClip(marqueeClip);
        composer.setAlignment(Pos.CENTER_LEFT);
        composer.getChildren().addAll(composeSlot, endedBar);
        HBox.setHgrow(composeSlot, Priority.ALWAYS);
        HBox.setHgrow(endedBar, Priority.ALWAYS);
        railBox.getStyleClass().add("rail");
        railBox.setAlignment(Pos.TOP_CENTER);
        railBox.setPadding(new Insets(16, 8, 16, 8));
        railBox.setMaxHeight(Double.MAX_VALUE);
        userBar = new UserBar(this::showAccount, actions::refresh,
                () -> DesktopUpdates.checkManually(shell.getScene().getWindow()), actions::exit);
        userBar.setProfile(this.self, selfColor, selfAvatar);
        accountView = new AccountView(new AccountActions() {
            @Override
            public void back() {
                showThread();
                markVisibleRead();
            }

            @Override
            public void changePassword(String oldPassword, String newPassword) {
                actions.changePassword(oldPassword, newPassword);
            }

            @Override
            public void uploadAvatar(String mime, String data) {
                actions.uploadAvatar(mime, data);
            }

            @Override
            public void clearAvatar() {
                actions.clearAvatar();
            }
        });
        accountView.setVisible(false);
        accountView.setManaged(false);
        memberView = new GroupMemberView(new GroupMemberActions() {
            @Override
            public void invite() {
                actions.showInvite(selectedGroup);
            }

            @Override
            public void rename(String name) {
                actions.renameGroup(selectedGroup, name);
            }

            @Override
            public void setAdmin(String username, boolean admin) {
                actions.adminGroup(selectedGroup, username, admin);
            }

            @Override
            public void kick(String username) {
                actions.kickGroup(selectedGroup, username);
            }

            @Override
            public void leave() {
                actions.leaveGroup(selectedGroup);
            }

            @Override
            public void disband() {
                actions.disbandGroup(selectedGroup);
            }
        });
        contactPane.setAlignment(Pos.TOP_CENTER);
        contactPane.setPadding(new Insets(48, 32, 32, 32));
        contactPane.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        contactPane.getStyleClass().add("contact-pane");
        contactPane.setVisible(false);
        contactPane.setManaged(false);
        buildThread();
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        renderMessages(false);
    }

    public Parent root() {
        ScrollPane listScroll = new ScrollPane(listBox);
        listScroll.setFitToWidth(true);
        listScroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(listScroll);
        VBox.setVgrow(listScroll, Priority.ALWAYS);
        VBox middle = new VBox(8, search, addFriends, startGroup, listScroll);
        middle.setPadding(new Insets(12, 8, 12, 8));
        middle.setPrefWidth(300);
        middle.setMinWidth(260);
        middle.setMaxHeight(Double.MAX_VALUE);
        middle.getStyleClass().add("column");
        Region rule = new Region();
        rule.getStyleClass().add("column-rule");
        rule.setMaxHeight(Double.MAX_VALUE);
        HBox columns = new HBox(railBox, rule, middle);
        columns.setFillHeight(true);
        columns.setMaxHeight(Double.MAX_VALUE);
        HBox.setHgrow(middle, Priority.ALWAYS);
        VBox left = new VBox(columns, userBar);
        left.setFillWidth(true);
        VBox.setVgrow(columns, Priority.ALWAYS);
        chatRow = new HBox(thread, memberView);
        chatRow.setFillHeight(true);
        HBox.setHgrow(thread, Priority.ALWAYS);
        StackPane right = new StackPane(chatRow, accountView, contactPane);
        right.getStyleClass().add("column");
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox body = new HBox(left, right);
        HBox.setHgrow(right, Priority.ALWAYS);
        body.setFillHeight(true);
        body.getStyleClass().add("main-root");
        shell = new StackPane(body);
        shell.setPickOnBounds(false);
        profileCard.attach(shell);
        return shell;
    }

    public String selected() {
        return selected;
    }

    public void apply(String color, Avatar avatar, List<PersonView> friends, List<PersonView> requests,
                      List<PersonView> outgoing, List<SessionView> sessions) {
        if (color != null && !color.isEmpty()) {
            selfColor = AvatarColors.normalize(color);
        }
        selfAvatar = avatar != null && avatar.present() ? avatar : Avatar.NONE;
        Map<String, Person> next = new LinkedHashMap<>();
        if (sessions != null) {
            for (SessionView session : sessions) {
                Person person = person(next, session.username());
                person.color = AvatarColors.normalize(session.color());
                person.online = session.online();
                person.preview = session.preview() == null ? "" : session.preview();
                person.time = session.time();
                person.unread = session.unread();
                Avatar face = session.avatar();
                person.avatar = face != null && face.present() ? face : Avatar.NONE;
            }
        }
        markFriends(next, friends, true, false);
        markFriends(next, requests, false, false);
        if (requests != null) {
            for (PersonView request : requests) {
                Person person = person(next, request.username());
                person.incoming = true;
                copyPerson(person, request);
            }
        }
        if (outgoing != null) {
            for (PersonView sent : outgoing) {
                Person person = person(next, sent.username());
                copyPerson(person, sent);
            }
        }
        people.clear();
        people.putAll(next);
        historyCache.keySet().removeIf(key -> key.startsWith("u:") && !people.containsKey(key.substring(2)));
        if (!selected.isEmpty() && !people.containsKey(selected)) {
            historyCache.remove(chatKey());
            cancelHistoryPage();
            selected = "";
            items.clear();
            leavePick();
            renderMessages(false);
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        userBar.setProfile(self, selfColor, selfAvatar);
        if (accountOpen) {
            accountView.setProfile(self, selfColor, selfAvatar);
        }
        repaintRecords();
    }

    public void setSelfAvatar(Avatar avatar) {
        selfAvatar = avatar != null && avatar.present() ? avatar : Avatar.NONE;
        renderRail();
        userBar.setProfile(self, selfColor, selfAvatar);
        if (accountOpen) {
            accountView.setProfile(self, selfColor, selfAvatar);
        }
        renderMessages(false);
        repaintRecords();
    }

    public void setPersonAvatar(String username, Avatar avatar) {
        if (username == null || username.isEmpty()) {
            return;
        }
        if (username.equals(self)) {
            setSelfAvatar(avatar);
            return;
        }
        Person person = people.get(username);
        if (person == null) {
            return;
        }
        person.avatar = avatar != null && avatar.present() ? avatar : Avatar.NONE;
        renderLists();
        if (username.equals(selected)) {
            renderMessages(false);
        }
        repaintRecords();
    }

    public void clearPasswords() {
        accountView.clearPasswords();
    }

    public void applyGroups(List<GroupView> groups) {
        rooms.clear();
        if (groups != null) {
            for (GroupView group : groups) {
                rooms.put(group.id(), new Room(group));
            }
        }
        historyCache.keySet().removeIf(key -> key.startsWith("g:") && !rooms.containsKey(key.substring(2)));
        if (!selectedGroup.isEmpty() && !rooms.containsKey(selectedGroup)) {
            cancelHistoryPage();
            selectedGroup = "";
            groupItems.clear();
            leavePick();
            showThread();
            renderMessages(false);
        } else if (membersOpen) {
            refreshMembers();
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
    }

    public boolean putGroup(GroupView group) {
        if (group == null || group.id().isEmpty()) {
            return false;
        }
        Room previous = rooms.get(group.id());
        // Marking the group read also echoes its current summary.
        if (previous != null && previous.toView().equals(group)) {
            return false;
        }
        rooms.put(group.id(), new Room(group));
        if (group.id().equals(selectedGroup) && membersOpen) {
            refreshMembers();
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        if (group.id().equals(selectedGroup) && (previous == null || previous.disbanded != group.disbanded()
                || !previous.members.equals(group.members()))) {
            renderMessages(false);
        }
        return previous == null;
    }

    public void dropGroup(String groupId) {
        rooms.remove(groupId);
        historyCache.remove("g:" + groupId);
        if (groupId != null && groupId.equals(selectedGroup)) {
            cancelHistoryPage();
            selectedGroup = "";
            groupItems.clear();
            leavePick();
            showThread();
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        renderMessages(false);
    }

    public void openGroup(String groupId) {
        if (groupId == null || !rooms.containsKey(groupId)) {
            return;
        }
        boolean switching = !groupId.equals(selectedGroup) || !selected.isEmpty();
        if (switching) {
            switchConversation();
        }
        contacts = false;
        selected = "";
        selectedGroup = groupId;
        ViewAnchor anchor = switching ? restoreHistoryCache() : readingAnchor();
        if (!actions.supportsHistoryPages()) {
            groupItems.clear();
            historyLoaded = false;
        }
        showThread();
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        if (actions.supportsHistoryPages()) {
            renderHistory(anchor, "", false);
            requestOpeningPage(anchor);
        } else {
            renderMessages(true);
            actions.loadGroup(groupId);
        }
    }

    public String openGroupId() {
        return selectedGroup;
    }

    public boolean showingGroup(String groupId) {
        return groupId != null && groupId.equals(selectedGroup) && showingLatest();
    }

    boolean showingLatest() {
        return historyLoaded && !historyNewer && !contacts && !accountOpen;
    }

    private void markVisibleRead() {
        // A read receipt covers the entire conversation, including any newer, unloaded pages.
        if (!showingLatest()) {
            return;
        }
        Room room = rooms.get(selectedGroup);
        Person person = people.get(selected);
        if (room != null) {
            actions.markGroupRead(room.id);
            if (room.unread == 0) {
                return;
            }
            room.unread = 0;
        } else if (person != null) {
            actions.markRead(person.username);
            if (person.unread == 0) {
                return;
            }
            person.unread = 0;
        } else {
            return;
        }
        renderRail();
        renderLists();
    }

    public boolean groupDisbanded(String groupId) {
        Room room = rooms.get(groupId);
        return room != null && room.disbanded;
    }

    public List<String> friendNames() {
        List<String> names = new ArrayList<>();
        for (Person person : people.values()) {
            if (person.friend) {
                names.add(person.username);
            }
        }
        names.sort(String::compareTo);
        return names;
    }

    public void showGroupHistory(String groupId, List<GroupLine> lines) {
        if (!groupId.equals(selectedGroup)) {
            return;
        }
        groupItems.clear();
        if (lines != null) {
            groupItems.addAll(lines);
        }
        renderMessages(true);
        historyLoaded = true;
        markVisibleRead();
    }

    public void appendGroupLines(String groupId, List<GroupLine> lines) {
        if (lines == null) {
            return;
        }
        if (!groupId.equals(selectedGroup)) {
            CachedThread cached = historyCache.get("g:" + groupId);
            if (cached != null) {
                for (GroupLine line : lines) {
                    for (int index = 0; index < cached.lines().size(); index++) {
                        if (cached.lines().get(index).id().equals(line.id())) {
                            cached.lines().set(index, line);
                            break;
                        }
                    }
                }
            }
            return;
        }
        ViewAnchor anchor = readingAnchor();
        for (GroupLine line : lines) {
            upsertGroupLine(line, anchor);
            if ("recall".equals(line.kind())) {
                fadeOpenQuotes(line.id());
            }
        }
        if (!historyNewer) {
            syncPreview();
        }
        renderLists();
        renderMessages(!actions.supportsHistoryPages() || (!historyNewer && anchor.bottom()));
        markVisibleRead();
    }

    public void groupReceipt(String groupId, String messageId, int unread) {
        boolean active = groupId.equals(selectedGroup);
        CachedThread cached = active ? null : historyCache.get("g:" + groupId);
        if (!active && cached == null) {
            return;
        }
        List<GroupLine> source = active ? groupItems : cached.lines();
        for (int index = 0; index < source.size(); index++) {
            GroupLine line = source.get(index);
            if (!messageId.equals(line.id())) {
                continue;
            }
            source.set(index, new GroupLine(
                    line.id(), line.from(), line.time(), line.kind(), line.body(), line.target(), unread,
                    line.filename(), line.length(), line.fileStatus(), line.pending(), line.waiting(),
                    line.quote(), line.pieceQuotes()));
            if (active) {
                renderMessages(false);
            }
            return;
        }
    }

    public void noteGroupCard(String groupId, String status) {
        boolean changed = false;
        for (Item item : items) {
            ChatRecord record = item.record;
            if (!"group_invite".equals(record.kind()) || !groupId.equals(record.filename()) || !self.equals(record.to())) {
                continue;
            }
            item.record = copy(record, record.time(), status, record.read());
            changed = true;
        }
        if (changed) {
            renderMessages(false);
        }
    }

    public void openPerson(String username) {
        if (username == null || username.isEmpty()) {
            return;
        }
        boolean switching = !selectedGroup.isEmpty() || !username.equals(selected);
        if (switching) {
            switchConversation();
        }
        contacts = false;
        selectedGroup = "";
        selected = username;
        ViewAnchor anchor = switching ? restoreHistoryCache() : readingAnchor();
        if (!actions.supportsHistoryPages()) {
            items.clear();
            historyLoaded = false;
        }
        showThread();
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        if (actions.supportsHistoryPages()) {
            renderHistory(anchor, "", false);
            requestOpeningPage(anchor);
        } else {
            renderMessages(true);
            actions.open(username);
        }
    }

    private void switchConversation() {
        rememberHistory();
        leavePick();
        Motion.finish(messageBox);
    }

    private void rememberHistory() {
        if (!actions.supportsHistoryPages() || chatKey().isEmpty()) {
            return;
        }
        boolean group = !selectedGroup.isEmpty();
        historyCache.put(chatKey(), new CachedThread(group ? List.of() : new ArrayList<>(items),
                group ? new ArrayList<>(groupItems) : List.of(), readingAnchor(), historyOlder, historyNewer));
        while (historyCache.size() > CACHED_THREADS) {
            historyCache.remove(historyCache.keySet().iterator().next());
        }
    }

    private ViewAnchor restoreHistoryCache() {
        cancelHistoryPage();
        items.clear();
        groupItems.clear();
        CachedThread cached = historyCache.remove(chatKey());
        historyOlder = cached != null && cached.older();
        historyNewer = cached != null && cached.newer();
        if (cached == null) {
            return ViewAnchor.BOTTOM;
        }
        if (!selectedGroup.isEmpty()) {
            int end = cachedEnd(cached.lines(), GroupLine::id, cached.anchor());
            int start = Math.max(0, end - HistoryPage.SIZE);
            groupItems.addAll(cached.lines().subList(start, end));
            historyOlder |= start > 0;
            historyNewer |= end < cached.lines().size();
        } else {
            int end = cachedEnd(cached.messages(), item -> item.record.id(), cached.anchor());
            int start = Math.max(0, end - HistoryPage.SIZE);
            items.addAll(cached.messages().subList(start, end));
            if (cached.anchor().bottom()) {
                cached.messages().subList(0, start).stream().filter(item -> item.pending).forEach(items::add);
                items.sort(Comparator.comparingLong(item -> item.record.time()));
            }
            historyOlder |= start > 0;
            historyNewer |= end < cached.messages().size();
        }
        if (!items.isEmpty() || !groupItems.isEmpty()) {
            Motion.conversation(messageBox);
        }
        return cached.anchor();
    }

    private static <T> int cachedEnd(List<T> rows, java.util.function.Function<T, String> id, ViewAnchor anchor) {
        if (!anchor.bottom()) {
            for (int index = 0; index < rows.size(); index++) {
                if (anchor.id().equals(id.apply(rows.get(index)))) {
                    return Math.min(rows.size(), index + HistoryPage.SIZE / 2);
                }
            }
        }
        return rows.size();
    }

    private void cancelHistoryPage() {
        arrivingMessages.clear();
        historyTimer.stop();
        historyLoaded = false;
        pendingPage = null;
        failedPage = null;
        historyStatus.setText("");
        historyLayout++;
        historyLayoutPending = false;
        historyAutoFill = false;
        historyJump = "";
    }

    public void refreshHistoryPage() {
        if (!chatKey().isEmpty()) {
            requestOpeningPage(readingAnchor());
        }
    }

    private void requestOpeningPage(ViewAnchor anchor) {
        if (!anchor.bottom() && !anchor.id().isEmpty()) {
            requestPage(HistoryPage.Mode.AROUND, anchor.id(), 0, false, true);
        } else {
            requestPage(HistoryPage.Mode.LATEST, "", 0, false, true);
        }
    }

    private void requestPage(HistoryPage.Mode mode, String anchor, long stamp, boolean locate, boolean fill) {
        boolean group = !selectedGroup.isEmpty();
        String conversation = group ? selectedGroup : selected;
        if (conversation.isEmpty()) {
            return;
        }
        var request = new HistoryPage.Request(++historyTicket, conversation, group, mode, stamp, anchor);
        var privateBefore = new HashMap<String, ChatRecord>();
        var groupBefore = new HashMap<String, GroupLine>();
        if (group) {
            groupItems.forEach(line -> groupBefore.put(line.id(), line));
        } else {
            items.forEach(item -> privateBefore.put(item.record.id(), item.record));
        }
        pendingPage = new PendingPage(request, locate, fill, privateBefore, groupBefore);
        failedPage = null;
        historyStatus.setText("");
        updateHistoryControls();
        historyTimer.playFromStart();
        actions.historyPage(request);
    }

    private void showHistoryProgress() {
        if (pendingPage != null) {
            historyStatus.setText(pendingPage.request().mode() == HistoryPage.Mode.BEFORE
                    ? "正在加载更早的消息…" : "正在同步消息…");
        }
    }

    private void historyTimedOut() {
        failedPage = pendingPage;
        pendingPage = null;
        historyStatus.setText("加载超时");
        updateHistoryControls();
    }

    private void loadEarlier() {
        if (!actions.supportsHistoryPages() || !historyOlder || pendingPage != null || failedPage != null
                || historyLayoutPending) {
            return;
        }
        if (!selectedGroup.isEmpty() && !groupItems.isEmpty()) {
            GroupLine first = groupItems.getFirst();
            requestPage(HistoryPage.Mode.BEFORE, first.id(), first.time(), false, false);
        } else if (!selected.isEmpty() && !items.isEmpty()) {
            ChatRecord first = items.getFirst().record;
            requestPage(HistoryPage.Mode.BEFORE, first.id(), first.time(), false, false);
        }
    }

    public void showHistoryPage(HistoryPage.Reply reply) {
        PendingPage pending = pendingPage;
        String expected = reply.group() ? selectedGroup : selected;
        if (pending == null || reply.ticket() != pending.request().ticket()
                || reply.group() != pending.request().group() || !reply.conversation().equals(expected)) {
            return;
        }
        historyTimer.stop();
        pendingPage = null;
        historyStatus.setText("");
        if (!reply.allowed()) {
            items.clear();
            groupItems.clear();
            historyLoaded = false;
            historyOlder = false;
            historyNewer = false;
            historyStatus.setText("此会话的消息已不可用");
            renderHistory(ViewAnchor.BOTTOM, "", false);
            return;
        }
        HistoryPage.Mode mode = pending.request().mode();
        if (!reply.found()) {
            if (pending.locate()) {
                historyStatus.setText("原消息已不可见");
                updateHistoryControls();
            } else {
                requestPage(HistoryPage.Mode.LATEST, "", 0, false, true);
            }
            return;
        }
        ViewAnchor view = readingAnchor();
        boolean prepend = mode == HistoryPage.Mode.BEFORE;
        boolean opening = !historyLoaded && !prepend && messageBox.getChildren().isEmpty();
        boolean refill = prepend && (reply.group() ? groupItems.isEmpty() : items.isEmpty());
        historyOlder = reply.older();
        if (!prepend) {
            historyNewer = reply.newer();
        }
        boolean sameGroupRows = reply.group() && groupItems.equals(reply.lines());
        if (reply.group()) {
            mergeGroupPage(reply.lines(), pending.groupBefore(), prepend);
        } else {
            mergePrivatePage(reply.messages(), pending.privateBefore(), prepend);
        }
        trimOlderView(prepend, view);
        if (refill) {
            syncPreview();
            renderLists();
        }
        if (mode == HistoryPage.Mode.LATEST) {
            view = ViewAnchor.BOTTOM;
        }
        renderHistory(view, pending.locate() ? pending.request().anchor() : "", pending.fill(), prepend || sameGroupRows);
        if (opening && !messageBox.getChildren().isEmpty()) {
            Motion.conversation(messageBox);
        }
        renderComposer();
        if (!prepend) {
            historyLoaded = true;
            markVisibleRead();
        }
    }

    private void mergePrivatePage(List<ChatRecord> page, Map<String, ChatRecord> before, boolean prepend) {
        var combined = new LinkedHashMap<String, Item>();
        for (ChatRecord record : page) {
            combined.put(record.id(), new Item(record, false));
        }
        for (Item item : items) {
            String id = item.record.id();
            ChatRecord previous = before.remove(id);
            if (prepend || (combined.containsKey(id) && !item.record.equals(previous))
                    || (!combined.containsKey(id) && ((!historyNewer && previous == null) || item.pending))) {
                combined.put(id, item);
            }
        }
        before.keySet().forEach(combined::remove);
        items.clear();
        items.addAll(combined.values());
        items.sort(Comparator.comparingLong((Item item) -> item.record.time()).thenComparing(item -> item.record.id()));
    }

    private void mergeGroupPage(List<GroupLine> page, Map<String, GroupLine> before, boolean prepend) {
        var combined = new LinkedHashMap<String, GroupLine>();
        page.forEach(line -> combined.put(line.id(), line));
        for (GroupLine line : groupItems) {
            GroupLine previous = before.remove(line.id());
            if (prepend || (!historyNewer && previous == null && !beforeGroupPage(line, page))
                    || (combined.containsKey(line.id()) && !line.equals(previous))) {
                combined.put(line.id(), line);
            }
        }
        before.keySet().forEach(combined::remove);
        groupItems.clear();
        groupItems.addAll(combined.values());
        groupItems.sort(GROUP_ORDER);
    }

    private void trimOlderView(boolean prepend, ViewAnchor view) {
        if (!prepend || view.bottom()) {
            return;
        }
        if (!selectedGroup.isEmpty() && groupItems.size() > MAX_LOADED_ROWS) {
            if (groupItems.subList(MAX_LOADED_ROWS - 1, groupItems.size()).stream()
                    .anyMatch(row -> row.id().equals(view.id()))) {
                return;
            }
            groupItems.subList(MAX_LOADED_ROWS, groupItems.size()).clear();
            historyNewer = true;
        } else if (selectedGroup.isEmpty() && items.size() > MAX_LOADED_ROWS) {
            if (items.subList(MAX_LOADED_ROWS - 1, items.size()).stream()
                    .anyMatch(row -> row.record.id().equals(view.id()))) {
                return;
            }
            items.subList(MAX_LOADED_ROWS, items.size()).removeIf(item -> !item.pending);
            historyNewer = true;
        }
    }

    public void showHistory(String username, List<ChatRecord> records) {
        if (!username.equals(selected)) {
            return;
        }
        Set<String> serverIds = new HashSet<>();
        if (records != null) {
            for (ChatRecord record : records) {
                serverIds.add(record.id());
            }
        }
        List<Item> pending = new ArrayList<>();
        for (Item item : items) {
            if (!serverIds.contains(item.record.id())) {
                pending.add(item);
            }
        }
        items.clear();
        if (records != null) {
            for (ChatRecord record : records) {
                items.add(new Item(record, false));
            }
        }
        items.addAll(pending);
        Person person = people.get(username);
        if (person != null) {
            ChatRecord last = lastRecord();
            if (last != null) {
                person.preview = previewRecord(last);
                person.time = last.time();
            } else {
                person.preview = "";
            }
        }
        renderLists();
        renderMessages(true);
        renderComposer();
        historyLoaded = true;
        markVisibleRead();
    }

    public void appendLocal(ChatRecord record) {
        place(record, false, false);
    }

    public void incoming(ChatRecord record) {
        if (record == null) {
            return;
        }
        String peer = peerOf(record);
        boolean open = peer.equals(selected) && showingLatest();
        place(record, false, !open);
        if (open) {
            markVisibleRead();
        }
    }

    public void ack(String id, long time) {
        if (deleteIfAck.remove(id)) {
            actions.hideMessage(id);
        }
        if (recallIfAck.remove(id)) {
            actions.recallMessage(id);
        }
        Item item = find(id);
        if (item != null) {
            item.undelivered = false;
            item.pending = false;
            ChatRecord was = item.record;
            item.record = copy(was, time > 0 ? time : was.time(), was.fileStatus(), was.read());
            Person person = people.get(peerOf(was));
            if (person != null && time > person.time) {
                person.time = time;
            }
            renderLists();
            renderMessages(false);
        }
        settleForward(id, true, false);
    }

    public void fail(String id) {
        Item item = find(id);
        if (item != null) {
            item.undelivered = true;
            renderMessages(false);
        }
        settleForward(id, false, item == null);
    }

    public void markRead(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Set<String> wanted = new HashSet<>(ids);
        for (CachedThread thread : historyCache.values()) {
            markRead(thread.messages(), wanted);
        }
        if (markRead(items, wanted)) {
            renderMessages(false);
        }
    }

    private static boolean markRead(List<Item> thread, Set<String> wanted) {
        boolean changed = false;
        for (Item item : thread) {
            if (!wanted.contains(item.record.id()) || item.record.read()) {
                continue;
            }
            item.record = copy(item.record, item.record.time(), item.record.fileStatus(), true);
            changed = true;
        }
        return changed;
    }

    public void noteIncoming(String username, String color, boolean online) {
        Person person = person(people, username);
        person.incoming = true;
        person.color = AvatarColors.normalize(color);
        person.online = online;
        renderRail();
        renderLists();
    }

    public void setOnline(String username, boolean online) {
        Person person = people.get(username);
        if (person != null) {
            person.online = online;
        }
        boolean membersChanged = false;
        for (Room room : rooms.values()) {
            if (room.setOnline(username, online)) {
                membersChanged = true;
            }
        }
        renderLists();
        renderHeader();
        if (membersChanged && membersOpen) {
            refreshMembers();
        }
        profileCard.refreshOnline(username, online);
        if (contacts) {
            renderContact();
        }
        repaintRecords();
    }

    public void noteRelation(String username, String color, boolean online, boolean friend) {
        Person person = person(people, username);
        person.color = AvatarColors.normalize(color);
        person.online = online;
        if (friend) {
            person.friend = true;
            person.incoming = false;
        }
        renderLists();
        renderHeader();
        renderComposer();
        renderMessages(false);
        repaintRecords();
    }

    public void clearIncoming(String username) {
        Person person = people.get(username);
        if (person == null) {
            return;
        }
        person.incoming = false;
        renderRail();
        renderLists();
        renderComposer();
        renderMessages(false);
    }

    public void fileStatus(String id, String status, long time) {
        if (deleteIfAck.remove(id)) {
            actions.hideMessage(id);
            removeDm(id);
            return;
        }
        if (recallIfAck.remove(id)) {
            applyDmRecall(id, time, "");
            actions.recallMessage(id);
            return;
        }
        Item item = find(id);
        if (item == null || "recall".equals(item.record.kind())) {
            return;
        }
        long nextTime = time > 0 ? time : item.record.time();
        item.undelivered = false;
        item.pending = false;
        item.record = copy(item.record, nextTime, status == null ? "" : status, item.record.read());
        renderMessages(false);
    }

    private void markFriends(Map<String, Person> next, List<PersonView> friends, boolean friend, boolean incoming) {
        if (friends == null) {
            return;
        }
        for (PersonView view : friends) {
            Person person = person(next, view.username());
            person.friend = person.friend || friend;
            person.incoming = person.incoming || incoming;
            copyPerson(person, view);
        }
    }

    private void leaveAccount() {
        if (!accountOpen) {
            return;
        }
        accountOpen = false;
        accountView.setVisible(false);
        accountView.setManaged(false);
        thread.setVisible(true);
        thread.setManaged(true);
    }

    private void showAccount() {
        messageMenu.hide();
        if (!accountOpen) {
            Motion.enter(accountView, 10, 0);
        }
        accountOpen = true;
        membersOpen = false;
        accountView.setProfile(self, selfColor, selfAvatar);
        thread.setVisible(false);
        thread.setManaged(false);
        memberView.setVisible(false);
        memberView.setManaged(false);
        membersButton.getStyleClass().remove("selected");
        accountView.setVisible(true);
        accountView.setManaged(true);
        renderSurface();
    }

    private void showMembers() {
        Room room = rooms.get(selectedGroup);
        if (room == null) {
            return;
        }
        membersOpen = true;
        accountOpen = false;
        accountView.setVisible(false);
        accountView.setManaged(false);
        thread.setVisible(true);
        thread.setManaged(true);
        memberView.show(room.toView(), self);
        memberView.setVisible(true);
        memberView.setManaged(true);
        Motion.enter(memberView, 16, 0);
        if (!membersButton.getStyleClass().contains("selected")) {
            membersButton.getStyleClass().add("selected");
        }
    }

    private void closeMembers() {
        membersOpen = false;
        memberView.setVisible(false);
        memberView.setManaged(false);
        membersButton.getStyleClass().remove("selected");
    }

    private void refreshMembers() {
        Room room = rooms.get(selectedGroup);
        if (room == null) {
            showThread();
            return;
        }
        memberView.show(room.toView(), self);
    }

    private void showThread() {
        accountOpen = false;
        membersOpen = false;
        accountView.setVisible(false);
        accountView.setManaged(false);
        closeMembers();
        thread.setVisible(true);
        thread.setManaged(true);
        renderSurface();
    }

    private static void copyPerson(Person person, PersonView view) {
        person.color = AvatarColors.normalize(view.color());
        person.online = view.online();
        Avatar avatar = view.avatar();
        person.avatar = avatar != null && avatar.present() ? avatar : Avatar.NONE;
    }

    private void place(ChatRecord record, boolean undelivered, boolean countUnread) {
        String peer = peerOf(record);
        Person person = person(people, peer);
        person.preview = previewRecord(record);
        if (record.time() > 0) {
            person.time = record.time();
        }
        boolean fresh = find(record.id()) == null;
        if (countUnread && fresh) {
            person.unread++;
        }
        if (peer.equals(selected)) {
            ViewAnchor anchor = readingAnchor();
            if (fresh) {
                boolean pending = self.equals(record.from()) && pickable(record.kind());
                if (!historyNewer || pending) {
                    Item item = new Item(record, undelivered);
                    item.pending = pending;
                    items.add(item);
                    animateArrival(record.id(), record.kind(), anchor);
                }
            }
            renderMessages(!actions.supportsHistoryPages() || (!historyNewer && anchor.bottom()));
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
    }

    private void submitText() {
        if (!selectedGroup.isEmpty()) {
            Room room = rooms.get(selectedGroup);
            if (room == null || room.disbanded) {
                return;
            }
            String text = input.getText() == null ? "" : input.getText().trim();
            if (text.isEmpty()) {
                return;
            }
            input.clear();
            Quote quote = takeQuote();
            actions.sendGroup(selectedGroup, text, UUID.randomUUID().toString(), quote, "");
            return;
        }
        if (selected.isEmpty()) {
            return;
        }
        Person person = people.get(selected);
        if (person == null || !person.friend) {
            return;
        }
        String text = input.getText() == null ? "" : input.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        input.clear();
        String id = UUID.randomUUID().toString();
        Quote quote = takeQuote();
        ChatRecord record = new ChatRecord(id, self, selected, System.currentTimeMillis(), "text", text, "", 0L, "", false, quote, "");
        place(record, false, false);
        actions.sendText(selected, text, id, quote, "");
    }

    private void onFileButton() {
        if (!selectedGroup.isEmpty()) {
            Room room = rooms.get(selectedGroup);
            if (room == null || room.disbanded) {
                return;
            }
            File file = chooseFile();
            if (file == null) {
                return;
            }
            Quote quote = takeQuote();
            actions.sendGroupFile(selectedGroup, file, UUID.randomUUID().toString(), quote);
            return;
        }
        if (selected.isEmpty()) {
            return;
        }
        Person person = people.get(selected);
        if (person == null || !person.friend) {
            return;
        }
        File file = chooseFile();
        if (file == null) {
            return;
        }
        String filename = FileNames.leaf(file.getName());
        if (filename.isEmpty()) {
            return;
        }
        String id = UUID.randomUUID().toString();
        Quote quote = takeQuote();
        ChatRecord record = new ChatRecord(id, self, selected, System.currentTimeMillis(), "file", filename, filename,
                file.length(), "waiting", false, quote, "");
        place(record, false, false);
        actions.sendFile(selected, file, id, quote);
    }

    private File chooseFile() {
        FileChooser chooser = new FileChooser();
        return chooser.showOpenDialog(fileButton.getScene() == null ? null : fileButton.getScene().getWindow());
    }

    private void buildThread() {
        ScrollPane scroll = new ScrollPane(messageBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("thread-scroll");
        OverlayScroll.install(scroll);
        scroll.vvalueProperty().addListener((obs, previous, value) -> {
            messageMenu.hide();
            cancelMarquee();
            if (value.doubleValue() < previous.doubleValue() && nearHistoryTop(scroll)) {
                loadEarlier();
            }
        });
        scroll.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (event.getDeltaY() > 0 && nearHistoryTop(scroll)) {
                loadEarlier();
            }
        });
        scroll.addEventFilter(MouseEvent.MOUSE_PRESSED, this::onMarqueePress);
        scroll.addEventFilter(MouseEvent.MOUSE_DRAGGED, this::onMarqueeDrag);
        scroll.addEventFilter(MouseEvent.MOUSE_RELEASED, this::onMarqueeRelease);
        messageBox.setFillWidth(true);
        messageBox.setPadding(new Insets(16));
        empty.setMouseTransparent(true);
        historyStatus.getStyleClass().add("history-notice");
        historyStatus.setMouseTransparent(true);
        historyStatus.visibleProperty().bind(historyStatus.textProperty().isNotEmpty());
        StackPane.setAlignment(historyStatus, Pos.TOP_CENTER);
        StackPane.setMargin(historyStatus, new Insets(5));
        historyAction.getStyleClass().add("history-action");
        StackPane.setAlignment(historyAction, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(historyAction, new Insets(0, 16, 8, 0));
        historyAction.setOnAction(event -> {
            if (failedPage != null) {
                PendingPage failed = failedPage;
                HistoryPage.Request previous = failed.request();
                requestPage(previous.mode(), previous.anchor(), previous.time(), failed.locate(), failed.fill());
            } else {
                requestPage(HistoryPage.Mode.LATEST, "", 0, false, true);
            }
        });
        historyAction.setVisible(false);
        threadCenter.getChildren().addAll(scroll, empty, marqueePane, historyStatus, historyAction);
        thread.sceneProperty().addListener((obs, previous, scene) -> {
            if (previous != null) {
                previous.removeEventFilter(KeyEvent.KEY_PRESSED, this::onPickEscape);
            }
            if (scene != null) {
                scene.addEventFilter(KeyEvent.KEY_PRESSED, this::onPickEscape);
            }
        });
        Region headerGap = new Region();
        HBox.setHgrow(headerGap, Priority.ALWAYS);
        lockSlot(headerFaces);
        HBox header = new HBox(8, headerFaces, headerName, headerStatus, headerGap, membersButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(12, 16, 12, 16));
        header.getStyleClass().add("thread-header");
        thread.setTop(header);
        thread.setCenter(threadCenter);
        thread.setBottom(composer);
        composer.setPadding(new Insets(12, 16, 16, 16));
        thread.getStyleClass().add("column");
    }

    private void renderRail() {
        railBox.getChildren().clear();
        Portrait selfPortrait = new Portrait(self, selfColor, selfAvatar, 40);
        selfPortrait.hideDot();
        selfPortrait.setMouseTransparent(true);
        chatButton.getStyleClass().remove("selected");
        contactsButton.getStyleClass().remove("selected");
        if (contacts) {
            contactsButton.getStyleClass().add("selected");
        } else {
            chatButton.getStyleClass().add("selected");
        }
        int unread = 0;
        int incoming = 0;
        for (Person person : people.values()) {
            unread += Math.max(person.unread, 0);
            if (person.incoming) {
                incoming++;
            }
        }
        for (Room room : rooms.values()) {
            unread += Math.max(room.unread, 0);
        }
        setBadge(chatBadge, unread);
        setBadge(contactsBadge, incoming);
        railBox.getChildren().addAll(selfPortrait, badgeButton(chatButton, chatBadge), badgeButton(contactsButton, contactsBadge));
    }

    private void renderLists() {
        listBox.getChildren().clear();
        if (addFriends.isVisible() != contacts) {
            Motion.enter(listBox, 0, contacts ? 6 : -6);
        }
        addFriends.setVisible(contacts);
        addFriends.setManaged(contacts);
        startGroup.setVisible(!contacts);
        startGroup.setManaged(!contacts);
        String needle = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        if (contacts) {
            renderContacts(needle);
            return;
        }
        List<Listed> rows = new ArrayList<>();
        for (Person person : people.values()) {
            if (matches(person, needle)) {
                rows.add(new Listed(person.username, person.preview, person.time, false));
            }
        }
        for (Room room : rooms.values()) {
            if (needle.isEmpty() || room.name.toLowerCase(Locale.ROOT).contains(needle)) {
                rows.add(new Listed(room.id, room.preview, room.time, true));
            }
        }
        rows.sort(listOrder());
        boolean groups = false;
        boolean split = false;
        for (Listed row : rows) {
            if (!row.group && groups && !split) {
                listBox.getChildren().add(listSplit());
                split = true;
            }
            if (row.group) {
                groups = true;
                listBox.getChildren().add(groupRow(rooms.get(row.key)));
            } else {
                listBox.getChildren().add(sessionRow(people.get(row.key)));
            }
        }
    }

    private void renderContacts(String needle) {
        List<Person> requests = filtered(true, needle);
        requests.sort(Comparator.comparing(person -> person.username));
        if (!requests.isEmpty()) {
            listBox.getChildren().add(section("申请"));
            for (Person person : requests) {
                listBox.getChildren().add(contactRow(person, "申请添加您为好友"));
            }
        }
        List<Person> friends = filtered(false, needle);
        friends.sort(Comparator.comparing(person -> person.username));
        if (!friends.isEmpty()) {
            listBox.getChildren().add(section("好友"));
            for (Person person : friends) {
                listBox.getChildren().add(contactRow(person, ""));
            }
        }
    }

    private List<Person> filtered(boolean incoming, String needle) {
        List<Person> rows = new ArrayList<>();
        for (Person person : people.values()) {
            boolean wanted = incoming ? person.incoming : person.friend;
            if (wanted && matches(person, needle)) {
                rows.add(person);
            }
        }
        return rows;
    }

    private void renderHeader() {
        Room room = rooms.get(selectedGroup);
        Person person = people.get(selected);
        boolean group = room != null && !selectedGroup.isEmpty();
        boolean show = group || (person != null && !selected.isEmpty());
        headerName.setVisible(show);
        headerName.setManaged(show);
        headerStatus.setVisible(show);
        headerStatus.setManaged(show);
        headerFaces.setVisible(show);
        headerFaces.setManaged(show);
        headerFaces.getChildren().clear();
        empty.setVisible(!show);
        membersButton.setVisible(group);
        membersButton.setManaged(group);
        if (!show) {
            return;
        }
        if (group) {
            HBox row = faceRow(room);
            hug(row);
            headerFaces.getChildren().add(row);
            headerName.setText(room.name);
            headerStatus.setText(room.disbanded ? "已解散" : "");
            return;
        }
        Portrait portrait = new Portrait(person.username, person.color, person.avatar, FACE_HEIGHT);
        portrait.setOnline(person.online);
        headerFaces.getChildren().add(portrait);
        headerName.setText(person.username);
        headerStatus.setText(person.online ? "在线" : "离线");
    }

    private void renderComposer() {
        renderSurface();
        String key = chatKey();
        if (!key.equals(composerChat)) {
            if (!composerChat.isEmpty() && !input.getText().isEmpty()) {
                drafts.put(composerChat, input.getText());
            }
            String draft = drafts.remove(key);
            input.setText(draft == null ? "" : draft);
            input.positionCaret(input.getLength());
            composerChat = key;
            pendingQuote = Quote.NONE;
        }
        paintQuoteBar();
        if (picking) {
            composer.setVisible(true);
            composer.setManaged(true);
            composeSlot.setVisible(true);
            composeSlot.setManaged(true);
            composeBox.setVisible(false);
            composeBox.setManaged(true);
            composeBox.setMouseTransparent(true);
            endedBar.setVisible(false);
            endedBar.setManaged(false);
            if (!pickBar.isVisible()) {
                Motion.enter(pickBar, 0, 6);
            }
            pickBar.setVisible(true);
            pickBar.setManaged(true);
            if (input.isFocused() && input.getScene() != null) {
                input.getScene().getRoot().requestFocus();
            }
            composer.setAlignment(Pos.CENTER_LEFT);
            refreshPickCopy();
            return;
        }
        if (pickBar.isVisible()) {
            Motion.fade(composeBox);
        }
        pickBar.setVisible(false);
        pickBar.setManaged(false);
        composeBox.setMouseTransparent(false);
        Room room = rooms.get(selectedGroup);
        boolean group = room != null && !selectedGroup.isEmpty();
        Person person = people.get(selected);
        boolean personChat = !group && person != null && person.friend;
        boolean live = group && !room.disbanded;
        composer.setVisible(personChat || group);
        composer.setManaged(personChat || group);
        boolean composing = personChat || live;
        composeSlot.setVisible(composing);
        composeSlot.setManaged(composing);
        composeBox.setVisible(composing);
        composeBox.setManaged(composing);
        boolean files = personChat || live;
        fileButton.setVisible(files);
        fileButton.setManaged(files);
        fileButton.setGraphic(toolIcon(FOLDER_ICON));
        fileButton.setAccessibleText("文件");
        boolean ended = group && room.disbanded;
        endedBar.setVisible(ended);
        endedBar.setManaged(ended);
        composer.setAlignment(ended ? Pos.CENTER : Pos.CENTER_LEFT);
        refreshSend();
    }

    private void refreshSend() {
        boolean ready = input.getText() != null && !input.getText().trim().isEmpty();
        if (ready) {
            if (!send.getStyleClass().contains("primary")) {
                send.getStyleClass().add("primary");
            }
        } else {
            send.getStyleClass().remove("primary");
        }
    }

    private String chatKey() {
        if (!selectedGroup.isEmpty()) {
            return "g:" + selectedGroup;
        }
        if (!selected.isEmpty()) {
            return "u:" + selected;
        }
        return "";
    }

    private void paintQuoteBar() {
        boolean show = pendingQuote != null && pendingQuote.present();
        quoteBar.setVisible(show);
        quoteBar.setManaged(show);
        quoteLabel.setText(show ? pendingQuote.line() : "");
    }

    private Quote takeQuote() {
        Quote quote = pendingQuote == null ? Quote.NONE : pendingQuote;
        pendingQuote = Quote.NONE;
        paintQuoteBar();
        return quote.present() ? quote : Quote.NONE;
    }

    private boolean canQuote(String id) {
        return snapshot(id).present();
    }

    private void beginQuote(String id) {
        Quote quote = snapshot(id);
        if (!quote.present()) {
            return;
        }
        pendingQuote = quote;
        renderComposer();
        Motion.enter(quoteBar, 0, 5);
        javafx.application.Platform.runLater(input::requestFocus);
    }

    private Quote snapshot(String id) {
        if (id == null || id.isEmpty()) {
            return Quote.NONE;
        }
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (!id.equals(line.id()) || !pickable(line.kind())) {
                    continue;
                }
                String filename = line.filename().isEmpty() ? line.body() : line.filename();
                return Quote.of(line.id(), line.from(), ChatTexts.quoteSummary(line.kind(), line.body(), filename));
            }
            return Quote.NONE;
        }
        for (Item item : items) {
            ChatRecord record = item.record;
            if (!id.equals(record.id()) || !pickable(record.kind())) {
                continue;
            }
            return Quote.of(record.id(), record.from(),
                    ChatTexts.quoteSummary(record.kind(), record.body(), record.filename()));
        }
        return Quote.NONE;
    }

    public void quoteGone(String id, String from, String to, String groupId) {
        if (groupId != null && !groupId.isEmpty()) {
            if (!groupId.equals(selectedGroup)) {
                return;
            }
        } else if (!selectedGroup.isEmpty() || selected.isEmpty()
                || (!selected.equals(from) && !selected.equals(to))) {
            return;
        }
        if (fadeOpenQuotes(id)) {
            renderMessages(false);
        }
    }

    private boolean fadeOpenQuotes(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        boolean changed = false;
        if (!selectedGroup.isEmpty()) {
            for (int index = 0; index < groupItems.size(); index++) {
                GroupLine line = groupItems.get(index);
                Quote next = Quote.fade(line.quote(), id);
                String pieces = PieceQuotes.markGone(line.pieceQuotes(), id);
                if (next.equals(line.quote()) && pieces.equals(line.pieceQuotes() == null ? "" : line.pieceQuotes())) {
                    continue;
                }
                groupItems.set(index, new GroupLine(
                        line.id(), line.from(), line.time(), line.kind(), line.body(), line.target(), line.unread(),
                        line.filename(), line.length(), line.fileStatus(), line.pending(), line.waiting(),
                        next, pieces));
                changed = true;
            }
        } else {
            for (Item item : items) {
                ChatRecord record = item.record;
                Quote next = Quote.fade(record.quote(), id);
                String pieces = PieceQuotes.markGone(record.pieceQuotes(), id);
                if (next.equals(record.quote()) && pieces.equals(record.pieceQuotes() == null ? "" : record.pieceQuotes())) {
                    continue;
                }
                item.record = new ChatRecord(
                        record.id(), record.from(), record.to(), record.time(), record.kind(), record.body(),
                        record.filename(), record.length(), record.fileStatus(), record.read(), next, pieces);
                changed = true;
            }
        }
        Quote nextPending = Quote.fade(pendingQuote, id);
        if (!nextPending.equals(pendingQuote)) {
            pendingQuote = nextPending;
            paintQuoteBar();
        }
        return changed;
    }

    private void pinQuote(VBox box, Quote quote) {
        Node strip = QuoteStrip.node(quote, () -> jumpTo(quote == null ? "" : quote.id()));
        if (strip != null) {
            box.getChildren().add(0, strip);
        }
    }

    private void jumpTo(String id) {
        if (picking || id == null || id.isEmpty()) {
            return;
        }
        if (messageRow(id) != null) {
            if (pendingPage != null && (historyLoaded || pendingPage.locate())) {
                pendingPage = null;
                historyTimer.stop();
                historyStatus.setText("");
                updateHistoryControls();
            }
            historyJump = id;
            scheduleHistoryLayout(new ViewAnchor(id, 0, false), false);
        } else if (actions.supportsHistoryPages()) {
            historyJump = "";
            requestPage(HistoryPage.Mode.AROUND, id, 0, true, true);
        } else {
            historyStatus.setText("原消息已不可见");
        }
    }

    private Node messageRow(String id) {
        for (Node row : messageBox.getChildren()) {
            if (id.equals(row.getProperties().get("msg"))) {
                return row;
            }
        }
        return null;
    }

    private static String quotedCopy(TextArea area, Quote quote) {
        String selected = area.getSelectedText();
        if (selected != null && !selected.isEmpty()) {
            return selected;
        }
        String all = area.getText();
        return Quote.above(quote, all == null ? "" : all);
    }

    private void animateArrival(String id, String kind, ViewAnchor anchor) {
        if (!anchor.bottom() || historyNewer || contacts || accountOpen || id == null || id.isEmpty()
                || "system".equals(kind) || "recall".equals(kind)) {
            return;
        }
        VBox block = new VBox(4);
        arrivingMessages.put(id, block);
        Motion.message(block, () -> arrivingMessages.remove(id, block));
    }

    private void renderMessages(boolean stick) {
        if (actions.supportsHistoryPages() && !chatKey().isEmpty()) {
            renderHistory(stick ? ViewAnchor.BOTTOM : readingAnchor(), "", false);
            return;
        }
        paintMessageRows(false);
        updateHistoryControls();
        if (stick) {
            String key = chatKey();
            javafx.application.Platform.runLater(() -> {
                ScrollPane scroll = messageScroll();
                if (scroll != null && key.equals(chatKey())) {
                    scroll.setVvalue(1);
                }
            });
        }
    }

    private void paintMessageRows(boolean keepLoadedRows) {
        messageMenu.hide();
        var previousRows = new HashMap<String, Node>();
        if (keepLoadedRows) {
            for (Node row : messageBox.getChildren()) {
                if (row.getProperties().get("msg") instanceof String id) {
                    previousRows.put(id, row);
                }
            }
        }
        Map<String, HBox> previousPicks = keepLoadedRows ? new HashMap<>(pickRows) : Map.of();
        pickRows.clear();
        prunePicked();
        var rows = new ArrayList<Node>();
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if ("system".equals(line.kind()) && "群已解散".equals(line.body())) {
                    continue;
                }
                rows.add(historyRow(line.id(), previousRows.get(line.id()), previousPicks, () -> groupLine(line)));
            }
        } else {
            for (Item item : items) {
                String id = item.record.id();
                rows.add(historyRow(id, previousRows.get(id), previousPicks, () -> line(item)));
            }
        }
        messageBox.getChildren().setAll(rows);
        joinPicked();
        refreshPickCopy();
    }

    private Node historyRow(String id, Node existing, Map<String, HBox> previousPicks, Supplier<Node> create) {
        if (existing != null) {
            HBox pick = previousPicks.get(id);
            if (pick != null) {
                pickRows.put(id, pick);
            }
            return existing;
        }
        Node row = create.get();
        row.getProperties().put("msg", id);
        return row;
    }

    private boolean nearHistoryTop(ScrollPane scroll) {
        double distance = Math.max(0, messageBox.getHeight() - scroll.getViewportBounds().getHeight());
        return scroll.getVvalue() * distance < 60;
    }

    private ViewAnchor readingAnchor() {
        if (historyLayoutPending) {
            return scheduledAnchor;
        }
        ScrollPane scroll = messageScroll();
        if (scroll == null || messageBox.getChildren().isEmpty()) {
            return ViewAnchor.BOTTOM;
        }
        double range = Math.max(0, messageBox.getHeight() - scroll.getViewportBounds().getHeight());
        double top = scroll.getVvalue() * range;
        if (range - top < 12 && !historyNewer) {
            return ViewAnchor.BOTTOM;
        }
        for (Node node : messageBox.getChildren()) {
            if (node.getBoundsInParent().getMaxY() > top && node.getProperties().get("msg") instanceof String id) {
                return new ViewAnchor(id, top - node.getBoundsInParent().getMinY(), false);
            }
        }
        return ViewAnchor.BOTTOM;
    }

    private void renderHistory(ViewAnchor anchor, String locate, boolean fill) {
        renderHistory(anchor, locate, fill, false);
    }

    private void renderHistory(ViewAnchor anchor, String locate, boolean fill, boolean keepLoadedRows) {
        if (!locate.isEmpty()) {
            historyJump = locate;
        }
        scheduleHistoryLayout(anchor, fill);
        paintMessageRows(keepLoadedRows);
        updateHistoryControls();
    }

    private void scheduleHistoryLayout(ViewAnchor anchor, boolean fill) {
        String jump = historyJump;
        ViewAnchor position = jump.isEmpty() ? anchor : new ViewAnchor(jump, 0, false);
        scheduledAnchor = position;
        historyLayoutPending = true;
        historyAutoFill |= fill;
        long layout = ++historyLayout;
        javafx.application.Platform.runLater(() -> {
            ScrollPane scroll = messageScroll();
            if (scroll == null || layout != historyLayout) {
                return;
            }
            scroll.applyCss();
            scroll.layout();
            Node target = messageRow(position.id());
            double viewport = scroll.getViewportBounds().getHeight();
            double range = messageBox.getHeight() - viewport;
            if (!jump.isEmpty()) {
                historyJump = "";
                if (target != null) {
                    Bounds bounds = target.getBoundsInParent();
                    if (range > 0) {
                        double y = Math.min(bounds.getMinY(), bounds.getCenterY() - viewport / 2);
                        scroll.setVvalue(Math.clamp(y / range, 0, 1));
                    }
                    Motion.highlight(target);
                }
            } else if (position.bottom()) {
                scroll.setVvalue(1);
            } else if (range > 0 && target != null) {
                double y = target.getBoundsInParent().getMinY() + position.offset();
                scroll.setVvalue(Math.clamp(y / range, 0, 1));
            }
            historyLayoutPending = false;
            boolean fillViewport = historyAutoFill;
            historyAutoFill = false;
            if (fillViewport && scroll.getViewportBounds().getHeight() > 0
                    && messageBox.getHeight() <= scroll.getViewportBounds().getHeight()) {
                loadEarlier();
            }
        });
    }

    private void updateHistoryControls() {
        historyAction.setText(failedPage == null ? "回到最新" : "重试加载");
        historyAction.setVisible(!chatKey().isEmpty() && (historyNewer || failedPage != null));
        historyAction.setDisable(pendingPage != null);
    }

    private ScrollPane messageScroll() {
        if (threadCenter.getChildren().isEmpty() || !(threadCenter.getChildren().get(0) instanceof ScrollPane scroll)) {
            return null;
        }
        return scroll;
    }

    private void beginPick(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        beginPick(List.of(id));
    }

    private void beginPick(List<String> ids) {
        List<String> live = new ArrayList<>();
        for (String id : ids) {
            if (id != null && !id.isEmpty()) {
                live.add(id);
            }
        }
        if (live.isEmpty()) {
            return;
        }
        double kept = scrollValue();
        picking = true;
        picked.clear();
        picked.addAll(live);
        messageMenu.hide();
        hideMarquee();
        renderMessages(false);
        renderComposer();
        restoreScroll(kept);
    }

    private void exitPick() {
        if (!picking) {
            return;
        }
        double kept = scrollValue();
        leavePick();
        renderMessages(false);
        renderComposer();
        restoreScroll(kept);
    }

    private void leavePick() {
        picking = false;
        picked.clear();
        marqueeArmed = false;
        hideMarquee();
        messageMenu.hide();
    }

    private void onPickEscape(KeyEvent event) {
        if (event.isConsumed() || editingName(event) || profileCard.showing() || messageMenu.open()) {
            return;
        }
        if (!picking || !thread.isVisible()) {
            return;
        }
        if (event.getCode() == KeyCode.C && event.isShortcutDown()) {
            event.consume();
            copyPicked();
            return;
        }
        if (event.getCode() != KeyCode.ESCAPE) {
            return;
        }
        event.consume();
        exitPick();
    }

    private boolean editingName(KeyEvent event) {
        if (!(event.getTarget() instanceof Node node)) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            if (current.getStyleClass().contains("member-name-field")) {
                return true;
            }
        }
        return false;
    }

    private double scrollValue() {
        ScrollPane scroll = messageScroll();
        return scroll == null ? 1 : scroll.getVvalue();
    }

    private void restoreScroll(double value) {
        if (!Double.isFinite(value)) {
            return;
        }
        javafx.application.Platform.runLater(() -> {
            ScrollPane scroll = messageScroll();
            if (scroll != null) {
                scroll.setVvalue(value);
            }
        });
    }

    private void prunePicked() {
        if (!picking) {
            return;
        }
        Set<String> live = new HashSet<>();
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (pickable(line.kind())) {
                    live.add(line.id());
                }
            }
        } else {
            for (Item item : items) {
                if (pickable(item.record.kind())) {
                    live.add(item.record.id());
                }
            }
        }
        picked.retainAll(live);
    }

    private static boolean pickable(String kind) {
        return "text".equals(kind) || "file".equals(kind);
    }

    private void copyPicked() {
        if (!picking || picked.isEmpty()) {
            return;
        }
        String text = copyText(pickedIds());
        if (text.isEmpty()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static String pickBlock(String from, long time, String body) {
        String who = from == null ? "" : from;
        String clock = TimeText.bubble(time);
        String text = body == null ? "" : body;
        String head = clock.isEmpty() ? who + ":" : "[" + clock + "]" + who + ":";
        return head + "\n" + text;
    }

    private void refreshPickCopy() {
        boolean ready = picking && !picked.isEmpty();
        paintAction(pickEach, ready);
        paintAction(pickMerge, ready);
        paintAction(pickCopy, ready);
        paintAction(pickDelete, ready);
        paintAction(pickRecall, picking && allRecallable());
    }

    private static void paintAction(Button button, boolean ready) {
        button.setDisable(!ready);
        if (ready) {
            button.getStyleClass().remove("locked");
        } else if (!button.getStyleClass().contains("locked")) {
            button.getStyleClass().add("locked");
        }
    }

    private boolean allRecallable() {
        if (!picking || picked.isEmpty()) {
            return false;
        }
        for (String id : picked) {
            if (!canRecall(id)) {
                return false;
            }
        }
        return true;
    }

    private boolean canDelete(String id) {
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (id.equals(line.id())) {
                    return pickable(line.kind());
                }
            }
            return false;
        }
        Item item = find(id);
        return item != null && pickable(item.record.kind());
    }

    private boolean canRecall(String id) {
        if (!selectedGroup.isEmpty()) {
            Room room = rooms.get(selectedGroup);
            if (room == null || room.disbanded) {
                return false;
            }
            for (GroupLine line : groupItems) {
                if (!id.equals(line.id())) {
                    continue;
                }
                if (!self.equals(line.from())) {
                    return false;
                }
                if (!pickable(line.kind())) {
                    return false;
                }
                return fresh(line.time());
            }
            return false;
        }
        Item item = find(id);
        if (item == null || !self.equals(item.record.from()) || !pickable(item.record.kind())) {
            return false;
        }
        if (item.undelivered) {
            return true;
        }
        return fresh(item.record.time());
    }

    private static boolean fresh(long time) {
        return time > 0 && System.currentTimeMillis() - time <= ChatTexts.RECALL_MS;
    }

    private void confirmDelete(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        String message = ids.size() == 1 ? "删除这条消息？" : "删除这" + ids.size() + "条消息？";
        if (!Confirms.ask(window(), message, "删除")) {
            return;
        }
        for (String id : ids) {
            deleteOne(id);
        }
    }

    private void confirmRecall(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (String id : ids) {
            if (!canRecall(id)) {
                return;
            }
        }
        String message = ids.size() == 1 ? "撤回这条消息？" : "撤回这" + ids.size() + "条消息？";
        if (!Confirms.ask(window(), message, "撤回")) {
            return;
        }
        for (String id : ids) {
            recallOne(id);
        }
    }

    private void deleteOne(String id) {
        if (selectedGroup.isEmpty()) {
            Item item = find(id);
            if (item != null && item.undelivered) {
                deleteIfAck.add(id);
                removeDm(id);
                return;
            }
            actions.hideMessage(id);
            return;
        }
        actions.hideGroupMessage(selectedGroup, id);
    }

    private void recallOne(String id) {
        if (!selectedGroup.isEmpty()) {
            actions.recallGroupMessage(selectedGroup, id);
            return;
        }
        Item item = find(id);
        if (item != null && item.undelivered) {
            recallIfAck.add(id);
            applyDmRecall(id, item.record.time(), "");
            return;
        }
        actions.recallMessage(id);
    }

    public void hideResult(String id, boolean ok, String message) {
        if (!ok) {
            if (message != null && !message.isEmpty()) {
                Alerts.show(message);
            }
            return;
        }
        if (!selectedGroup.isEmpty() && removeGroupLine(id)) {
            return;
        }
        removeDm(id);
    }

    public void recallResult(String id, boolean ok, String message, long time, String from, String to) {
        if (!ok) {
            if (message != null && !message.isEmpty()) {
                Alerts.show(message);
            }
            return;
        }
        if (replaceGroupRecall(id)) {
            return;
        }
        if (find(id) != null) {
            applyDmRecall(id, time, from);
            return;
        }
        noteRecallPreview(from, to, time);
    }

    private boolean replaceGroupRecall(String id) {
        for (int index = 0; index < groupItems.size(); index++) {
            GroupLine line = groupItems.get(index);
            if (!id.equals(line.id())) {
                continue;
            }
            if (!"recall".equals(line.kind())) {
                groupItems.set(index, new GroupLine(
                        line.id(), line.from(), line.time(), "recall", "", line.target(), 0));
                picked.remove(id);
            }
            fadeOpenQuotes(id);
            syncPreview();
            renderMessages(false);
            renderLists();
            return true;
        }
        return false;
    }

    public void recalled(String id, String from, long time) {
        if (find(id) != null) {
            applyDmRecall(id, time, from);
            return;
        }
        noteRecallPreview(from, "", time);
    }

    private void noteRecallPreview(String from, String to, long time) {
        String peer = self.equals(from) ? to : from;
        if (peer == null || peer.isEmpty()) {
            return;
        }
        Person person = people.get(peer);
        if (person == null) {
            return;
        }
        if (time > 0 && person.time > time) {
            return;
        }
        person.preview = ChatTexts.notice(from, self.equals(from));
        if (time > 0) {
            person.time = time;
        }
        renderLists();
    }

    private void applyDmRecall(String id, long time, String from) {
        Item item = find(id);
        if (item == null) {
            return;
        }
        long next = time > 0 ? time : item.record.time();
        String who = from == null || from.isEmpty() ? item.record.from() : from;
        item.undelivered = false;
        item.record = new ChatRecord(item.record.id(), who, item.record.to(), next, "recall", "", "", 0L, "", item.record.read());
        picked.remove(id);
        String peer = peerOf(item.record);
        if (selectedGroup.isEmpty() && peer.equals(selected)) {
            fadeOpenQuotes(id);
            syncPreview();
            renderMessages(false);
            renderLists();
            return;
        }
        Person person = people.get(peer);
        if (person != null && person.time <= next) {
            person.preview = ChatTexts.notice(who, self.equals(who));
            if (next > 0) {
                person.time = next;
            }
            renderLists();
        }
    }

    private void removeDm(String id) {
        Item item = find(id);
        if (item == null) {
            return;
        }
        String peer = peerOf(item.record);
        long time = item.record.time();
        items.remove(item);
        CachedThread cached = historyCache.get("u:" + peer);
        if (cached != null) {
            cached.messages().remove(item);
        }
        picked.remove(id);
        if (selectedGroup.isEmpty() && peer.equals(selected)) {
            afterRemoval(id, time, items.isEmpty());
            return;
        }
        Person person = people.get(peer);
        if (person == null || person.time > time) {
            return;
        }
        ChatRecord last = null;
        for (Item kept : cached == null ? items : cached.messages()) {
            if (!peer.equals(peerOf(kept.record))) {
                continue;
            }
            if (last == null || kept.record.time() >= last.time()) {
                last = kept.record;
            }
        }
        person.preview = last == null ? "" : previewRecord(last);
        if (last != null && last.time() > 0) {
            person.time = last.time();
        }
        renderLists();
    }

    private boolean removeGroupLine(String id) {
        for (int index = 0; index < groupItems.size(); index++) {
            if (id.equals(groupItems.get(index).id())) {
                GroupLine removed = groupItems.remove(index);
                picked.remove(id);
                afterRemoval(id, removed.time(), groupItems.isEmpty());
                return true;
            }
        }
        return false;
    }

    private void afterRemoval(String id, long time, boolean empty) {
        syncPreview();
        renderMessages(false);
        renderLists();
        if (empty && historyOlder && pendingPage == null) {
            // The deleted row is the only remaining cursor for the preceding page.
            requestPage(HistoryPage.Mode.BEFORE, id, time, false, true);
        }
    }

    private void syncPreview() {
        if (historyNewer && actions.supportsHistoryPages()) {
            return;
        }
        if (!selectedGroup.isEmpty()) {
            Room room = rooms.get(selectedGroup);
            if (room == null) {
                return;
            }
            GroupLine last = lastShownGroup();
            room.preview = last == null ? "" : previewLine(last);
            if (last != null && last.time() > 0) {
                room.time = last.time();
            }
            return;
        }
        if (selected.isEmpty()) {
            return;
        }
        Person person = people.get(selected);
        if (person == null) {
            return;
        }
        ChatRecord last = lastRecord();
        person.preview = last == null ? "" : previewRecord(last);
        if (last != null && last.time() > 0) {
            person.time = last.time();
        }
    }

    private GroupLine lastShownGroup() {
        for (int index = groupItems.size() - 1; index >= 0; index--) {
            GroupLine line = groupItems.get(index);
            if ("system".equals(line.kind()) && "群已解散".equals(line.body())) {
                continue;
            }
            return line;
        }
        return null;
    }

    private String previewRecord(ChatRecord record) {
        if (record == null) {
            return "";
        }
        if ("recall".equals(record.kind())) {
            return ChatTexts.notice(record.from(), self.equals(record.from()));
        }
        return ChatTexts.preview(record.kind(), record.body(), record.filename(), self.equals(record.from()));
    }

    private String previewLine(GroupLine line) {
        if ("recall".equals(line.kind())) {
            return ChatTexts.notice(line.from(), self.equals(line.from()));
        }
        if ("ding".equals(line.kind()) && self.equals(line.from()) && !line.target().isEmpty()) {
            return "提醒" + line.target() + "查看";
        }
        if ("file".equals(line.kind())) {
            String name = line.filename().isEmpty() ? line.body() : line.filename();
            return "[文件] " + name;
        }
        if ("text".equals(line.kind()) && Transcript.parse(line.body()) != null) {
            return "聊天记录";
        }
        String body = line.body();
        return body == null ? "" : body;
    }

    private HBox centeredNotice(String text) {
        Label label = new Label(text == null ? "" : text);
        label.setWrapText(true);
        label.setAlignment(Pos.CENTER);
        label.setMaxWidth(Double.MAX_VALUE);
        label.getStyleClass().add("system-line");
        HBox row = new HBox(label);
        row.setAlignment(Pos.CENTER);
        row.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        return row;
    }

    private HBox finishPick(HBox row, String id) {
        if (id == null || id.isEmpty()) {
            return row;
        }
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
        boolean on = picked.contains(id);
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
        row.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            if (picking) {
                event.consume();
            }
        });
        if (picking) {
            for (Node child : row.getChildren()) {
                if (child != slot) {
                    child.setMouseTransparent(true);
                }
            }
        }
        row.setOnMouseClicked(event -> {
            if (!picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                return;
            }
            event.consume();
            togglePick(id);
        });
        row.getProperties().put("msg", id);
        pickRows.put(id, row);
        return row;
    }

    private void togglePick(String id) {
        if (picked.contains(id)) {
            picked.remove(id);
        } else {
            picked.add(id);
        }
        paintPick(id);
    }

    private void paintPick(String id) {
        HBox row = pickRows.get(id);
        if (row == null) {
            refreshPickCopy();
            return;
        }
        boolean on = picked.contains(id);
        if (on) {
            if (!row.getStyleClass().contains("picked")) {
                row.getStyleClass().add("picked");
            }
        } else {
            row.getStyleClass().remove("picked");
        }
        Node mark = row.lookup(".pick-mark");
        if (mark instanceof Parent parent) {
            if (on) {
                if (!mark.getStyleClass().contains("checked")) {
                    mark.getStyleClass().add("checked");
                }
            } else {
                mark.getStyleClass().remove("checked");
            }
            for (Node child : parent.getChildrenUnmodifiable()) {
                child.setVisible(on);
            }
        }
        joinPicked();
        refreshPickCopy();
    }

    private void joinPicked() {
        messageBox.setSpacing(12);
        var children = messageBox.getChildren();
        for (int index = 0; index < children.size(); index++) {
            Node node = children.get(index);
            if (node instanceof Region region) {
                VBox.setMargin(region, Insets.EMPTY);
            }
            boolean on = picking && node.getStyleClass().contains("picked");
            boolean above = on && index > 0 && children.get(index - 1).getStyleClass().contains("picked");
            boolean below = on && index + 1 < children.size() && children.get(index + 1).getStyleClass().contains("picked");
            setClass(node, "join-above", above);
            setClass(node, "join-below", below);
        }
    }

    private static void setClass(Node node, String name, boolean on) {
        if (on) {
            if (!node.getStyleClass().contains(name)) {
                node.getStyleClass().add(name);
            }
            return;
        }
        node.getStyleClass().remove(name);
    }

    private void onMarqueePress(MouseEvent event) {
        marqueeArmed = false;
        marqueeLive = false;
        if (picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
            return;
        }
        if (!(event.getTarget() instanceof Node target) || insideBubble(target) || insideChrome(target)) {
            return;
        }
        Point2D point = marqueePane.sceneToLocal(event.getSceneX(), event.getSceneY());
        if (point == null) {
            return;
        }
        marqueeArmed = true;
        marqueeX = point.getX();
        marqueeY = point.getY();
    }

    private boolean insideBubble(Node node) {
        for (Node current = node; current != null && current != messageBox; current = current.getParent()) {
            if (current.getStyleClass().contains("bubble-mine") || current.getStyleClass().contains("bubble-other")) {
                return true;
            }
        }
        return false;
    }

    private boolean insideChrome(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current instanceof Button) {
                return true;
            }
            if (current.getStyleClass().contains("scroll-bar")
                    || current.getStyleClass().contains("thumb")
                    || current.getStyleClass().contains("increment-button")
                    || current.getStyleClass().contains("decrement-button")
                    || current.getStyleClass().contains("track")) {
                return true;
            }
        }
        return false;
    }

    private void onMarqueeDrag(MouseEvent event) {
        if (!marqueeArmed || picking) {
            return;
        }
        Point2D point = marqueePane.sceneToLocal(event.getSceneX(), event.getSceneY());
        if (point == null) {
            return;
        }
        double x = point.getX();
        double y = point.getY();
        if (!marqueeLive && Math.hypot(x - marqueeX, y - marqueeY) < 4) {
            return;
        }
        marqueeLive = true;
        showMarquee(x, y);
        event.consume();
    }

    private void onMarqueeRelease(MouseEvent event) {
        if (!marqueeArmed) {
            return;
        }
        boolean live = marqueeLive;
        marqueeArmed = false;
        marqueeLive = false;
        if (!live) {
            hideMarquee();
            return;
        }
        suppressClick = true;
        javafx.application.Platform.runLater(() -> suppressClick = false);
        Bounds box = marquee.localToScene(marquee.getBoundsInLocal());
        hideMarquee();
        List<String> hits = new ArrayList<>();
        for (Map.Entry<String, HBox> entry : pickRows.entrySet()) {
            HBox row = entry.getValue();
            if (row.getScene() == null) {
                continue;
            }
            if (row.localToScene(row.getBoundsInLocal()).intersects(box)) {
                hits.add(entry.getKey());
            }
        }
        if (!hits.isEmpty()) {
            event.consume();
            beginPick(hits);
        }
    }

    private void showMarquee(double x, double y) {
        marqueePane.setVisible(true);
        marqueePane.setLayoutX(0);
        marqueePane.setLayoutY(0);
        marqueePane.resize(Math.max(threadCenter.getWidth(), 1), Math.max(threadCenter.getHeight(), 1));
        marqueePane.toFront();
        marquee.setX(Math.min(marqueeX, x));
        marquee.setY(Math.min(marqueeY, y));
        marquee.setWidth(Math.abs(x - marqueeX));
        marquee.setHeight(Math.abs(y - marqueeY));
    }

    private void hideMarquee() {
        marqueeLive = false;
        marqueePane.setVisible(false);
        marquee.setWidth(0);
        marquee.setHeight(0);
    }

    private void cancelMarquee() {
        marqueeArmed = false;
        hideMarquee();
    }

    private HBox line(Item item) {
        ChatRecord record = item.record;
        if ("recall".equals(record.kind())) {
            HBox row = centeredNotice(ChatTexts.notice(record.from(), self.equals(record.from())));
            row.getProperties().put("msg", record.id());
            return row;
        }
        boolean mine = self.equals(record.from());
        Node bubble = bubble(item, mine, mine);
        return pack(bubble, meta(item, mine), record.from(), record.id(), record.kind(), true);
    }

    private Node bubble(Item item, boolean mine, boolean selfRight) {
        ChatRecord record = item.record;
        VBox box = new VBox(8);
        box.getStyleClass().add(mine ? "bubble-mine" : "bubble-other");
        box.setMaxWidth(280);
        if ("file".equals(record.kind())) {
            boolean receive = !mine && "waiting".equals(record.fileStatus()) && !item.undelivered;
            boolean cancel = mine && "waiting".equals(record.fileStatus()) && !item.undelivered;
            String sub = item.undelivered ? "未送达" : ChatTexts.fileLine(record.fileStatus(), record.length(), mine);
            Button close = fillFile(box, record.filename(), sub, receive,
                    () -> actions.receiveFile(record.from(), record.filename(), record.length(), record.id()),
                    cancel, () -> actions.cancelFile(record.id()), record.id(), record.quote());
            pinQuote(box, record.quote());
            return beside(box, close, selfRight);
        }
        if ("text".equals(record.kind())) {
            Transcript transcript = Transcript.parse(record.body());
            if (transcript != null) {
                box.getChildren().add(RecordCard.node(transcript, () -> {
                    if (!picking) {
                        openRecord(transcript, record.pieceQuotes(), window());
                    }
                }));
                armMenu(box, Quote.above(record.quote(), record.body()), record.id());
                pinQuote(box, record.quote());
                return box;
            }
            TextArea text = selectable(ChatTexts.cardBody(record.kind(), record.body(), mine));
            box.getChildren().add(text);
            armMenu(box, () -> quotedCopy(text, record.quote()), record.id());
            pinQuote(box, record.quote());
            return box;
        }
        Label text = new Label(ChatTexts.cardBody(record.kind(), record.body(), mine));
        text.setWrapText(true);
        text.getStyleClass().add("bubble-text");
        box.getChildren().add(text);
        if (showRequestButtons(record)) {
            Button accept = new Button("同意");
            Button reject = new Button("拒绝");
            accept.getStyleClass().add("primary");
            accept.setOnAction(event -> actions.accept(record.from()));
            reject.setOnAction(event -> actions.reject(record.from()));
            box.getChildren().add(new HBox(8, accept, reject));
        }
        if (showGroupButtons(record)) {
            Button accept = new Button("同意");
            Button reject = new Button("拒绝");
            accept.getStyleClass().add("primary");
            accept.setOnAction(event -> answerInvite(record, true));
            reject.setOnAction(event -> answerInvite(record, false));
            box.getChildren().add(new HBox(8, accept, reject));
        }
        return box;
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
            if (focused) {
                clearOtherSelections(area);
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

    private void clearOtherSelections(TextArea current) {
        for (Node node : messageBox.lookupAll(".bubble-text")) {
            if (node instanceof TextArea other && other != current) {
                other.deselect();
            }
        }
    }

    private static String copyRange(TextArea area) {
        String selected = area.getSelectedText();
        if (selected != null && !selected.isEmpty()) {
            return selected;
        }
        String all = area.getText();
        return all == null ? "" : all;
    }

    private Button fillFile(VBox box, String filename, String sub, boolean open, Runnable onOpen, boolean cancel,
                            Runnable onCancel, String id, Quote quote) {
        Label name = new Label(filename == null ? "" : filename);
        name.getStyleClass().add("file-name");
        name.setWrapText(true);
        Label status = new Label(sub == null ? "" : sub);
        status.getStyleClass().add("file-sub");
        StackPane art = new StackPane();
        art.getStyleClass().add("file-art");
        art.setMinHeight(92);
        Label ext = new Label(extension(filename));
        ext.getStyleClass().add("file-ext");
        art.getChildren().add(ext);
        box.getChildren().addAll(name, status, art);
        if (open) {
            name.setMouseTransparent(true);
            status.setMouseTransparent(true);
            ext.setMouseTransparent(true);
            art.setMouseTransparent(true);
            box.setCursor(Cursor.HAND);
            box.setOnMouseClicked(event -> {
                if (picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                    return;
                }
                onOpen.run();
            });
        }
        armMenu(box, Quote.above(quote, filename), id);
        if (!cancel) {
            return null;
        }
        Button close = new Button("×");
        close.getStyleClass().add("file-cancel");
        close.setFocusTraversable(false);
        close.setAccessibleText("取消");
        close.setMinSize(Button.USE_PREF_SIZE, Button.USE_PREF_SIZE);
        close.setMaxSize(Button.USE_PREF_SIZE, Button.USE_PREF_SIZE);
        close.setOnMouseClicked(event -> {
            event.consume();
            if (picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                return;
            }
            onCancel.run();
        });
        return close;
    }

    private Node beside(VBox card, Button close, boolean selfRight) {
        if (close == null) {
            return card;
        }
        HBox row = selfRight ? new HBox(6, close, card) : new HBox(6, card, close);
        row.setAlignment(Pos.BOTTOM_LEFT);
        return row;
    }

    private void armMenu(Node bubble, Supplier<String> text, String id) {
        bubble.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            event.consume();
            if (picking) {
                return;
            }
            String value = text.get();
        Runnable delete = canDelete(id) ? () -> confirmDelete(List.of(id)) : null;
        Runnable recall = canRecall(id) ? () -> confirmRecall(List.of(id)) : null;
        Runnable quote = canQuote(id) ? () -> beginQuote(id) : null;
        messageMenu.show(bubble, event.getScreenX(), event.getScreenY(), value == null ? "" : value,
                () -> beginPick(id), () -> forwardSingle(id), delete, recall, quote);
        });
    }

    private void armMenu(Node bubble, String text, String id) {
        String value = text == null ? "" : text;
        armMenu(bubble, () -> value, id);
    }

    private void answerInvite(ChatRecord record, boolean accept) {
        Item item = find(record.id());
        if (item != null) {
            item.record = copy(item.record, item.record.time(), accept ? "accepted" : "rejected", item.record.read());
            renderMessages(false);
        }
        if (accept) {
            actions.acceptGroup(record.filename());
        } else {
            actions.rejectGroup(record.filename());
        }
    }

    private Node groupLine(GroupLine line) {
        if ("recall".equals(line.kind())) {
            Label label = new Label(ChatTexts.notice(line.from(), self.equals(line.from())));
            label.setWrapText(true);
            label.setMaxWidth(Double.MAX_VALUE);
            label.setAlignment(Pos.CENTER);
            label.getStyleClass().add("system-line");
            label.getProperties().put("msg", line.id());
            return label;
        }
        if ("system".equals(line.kind())) {
            Label label = new Label(line.body());
            label.setWrapText(true);
            label.setMaxWidth(Double.MAX_VALUE);
            label.setAlignment(Pos.CENTER);
            label.getStyleClass().add("system-line");
            return label;
        }
        boolean ding = "ding".equals(line.kind());
        boolean file = "file".equals(line.kind());
        boolean mine = self.equals(line.from()) && ("text".equals(line.kind()) || ding || file);
        boolean selfRight = self.equals(line.from());
        VBox bubble = new VBox(8);
        bubble.getStyleClass().add(mine ? "bubble-mine" : "bubble-other");
        bubble.setMaxWidth(280);
        Node card = bubble;
        if ("text".equals(line.kind())) {
            Transcript transcript = Transcript.parse(line.body());
            if (transcript != null) {
                bubble.getChildren().add(RecordCard.node(transcript, () -> {
                    if (!picking) {
                        openRecord(transcript, line.pieceQuotes(), window());
                    }
                }));
                armMenu(bubble, Quote.above(line.quote(), line.body()), line.id());
            } else {
                TextArea text = selectable(line.body());
                bubble.getChildren().add(text);
                armMenu(bubble, () -> quotedCopy(text, line.quote()), line.id());
            }
        } else if (file) {
            String filename = line.filename().isEmpty() ? line.body() : line.filename();
            String sub = mine
                    ? ChatTexts.groupFileSummary(line.pending())
                    : ChatTexts.fileLine(line.fileStatus(), line.length(), false);
            boolean receive = !mine && "waiting".equals(line.fileStatus());
            Button close = fillFile(bubble, filename, sub, mine || receive, () -> {
                if (mine) {
                    actions.showFileStates(line.id());
                } else {
                    actions.receiveFile(line.from(), filename, line.length(), line.id());
                }
            }, mine && line.waiting() > 0, () -> actions.cancelFile(line.id()), line.id(), line.quote());
            card = beside(bubble, close, selfRight);
        } else {
            Label text = new Label(ding && mine ? dingText(line) : line.body());
            text.setWrapText(true);
            text.getStyleClass().add("bubble-text");
            bubble.getChildren().add(text);
        }
        Label time = new Label(TimeText.bubble(line.time()));
        time.getStyleClass().add("meta");
        HBox meta = new HBox(8, time);
        if (mine && "text".equals(line.kind())) {
            Button mark = new Button(line.unread() <= 0 ? "全部已读" : line.unread() + "人未读");
            mark.getStyleClass().add("read-link");
            String messageId = line.id();
            mark.setOnAction(event -> actions.showReaders(messageId));
            meta.getChildren().add(mark);
        }
        if ("text".equals(line.kind()) || file) {
            pinQuote(bubble, line.quote());
        }
        return pack(card, meta, line.from(), line.id(), line.kind(), false);
    }

    private static String dingText(GroupLine line) {
        if (line.target().isEmpty()) {
            return line.body();
        }
        return "提醒" + line.target() + "查看";
    }

    private GroupMember memberOf(String username) {
        Room room = rooms.get(selectedGroup);
        if (room == null) {
            return null;
        }
        for (GroupMember member : room.members) {
            if (username.equals(member.username())) {
                return member;
            }
        }
        return null;
    }

    private boolean beforeGroupPage(GroupLine line, List<GroupLine> page) {
        // Recalls and file updates can refer to a page we haven't loaded.
        return historyOlder && !page.isEmpty() && GROUP_ORDER.compare(line, page.getFirst()) < 0;
    }

    private void upsertGroupLine(GroupLine line, ViewAnchor anchor) {
        for (int index = 0; index < groupItems.size(); index++) {
            if (line.id().equals(groupItems.get(index).id())) {
                groupItems.set(index, line);
                return;
            }
        }
        if (historyNewer || beforeGroupPage(line, groupItems)) {
            return;
        }
        groupItems.add(line);
        groupItems.sort(GROUP_ORDER);
        animateArrival(line.id(), line.kind(), anchor);
    }

    private HBox meta(Item item, boolean mine) {
        ChatRecord record = item.record;
        Label time = new Label(TimeText.bubble(record.time()));
        time.getStyleClass().add("meta");
        HBox row = new HBox(8, time);
        if (mine) {
            String status;
            if (item.undelivered) {
                status = "未送达";
            } else if (record.read()) {
                status = "已读";
            } else {
                status = "已发送";
            }
            Label mark = new Label(status);
            mark.getStyleClass().add(item.undelivered ? "undelivered" : "meta");
            row.getChildren().add(mark);
        }
        return row;
    }

    private boolean showRequestButtons(ChatRecord record) {
        if (!"request".equals(record.kind()) || !self.equals(record.to())) {
            return false;
        }
        Person person = people.get(record.from());
        if (person == null || !person.incoming) {
            return false;
        }
        String latest = "";
        for (Item item : items) {
            ChatRecord current = item.record;
            if ("request".equals(current.kind()) && record.from().equals(current.from())) {
                latest = current.id();
            }
        }
        return record.id().equals(latest);
    }

    private boolean showGroupButtons(ChatRecord record) {
        return "group_invite".equals(record.kind())
                && self.equals(record.to())
                && "pending".equals(record.fileStatus());
    }

    private Button sessionRow(Person person) {
        Portrait portrait = new Portrait(person.username, person.color, person.avatar, 40);
        portrait.setOnline(person.online);
        portrait.setUnread(person.unread);
        Label name = new Label(person.username);
        name.getStyleClass().add("row-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMinWidth(0);
        name.setMaxWidth(150);
        Label preview = previewLabel(person.preview);
        Label time = new Label(TimeText.list(person.time));
        time.getStyleClass().add("row-time");
        VBox text = new VBox(2, name, preview);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox graphic = new HBox(8, faceSlot(portrait), text, time);
        graphic.setAlignment(Pos.CENTER_LEFT);
        return rowButton(person.username, graphic);
    }

    private static Label previewLabel(String text) {
        Label preview = new Label(oneLine(text));
        preview.getStyleClass().add("row-preview");
        preview.setWrapText(false);
        preview.setTextOverrun(OverrunStyle.ELLIPSIS);
        preview.setMinWidth(0);
        preview.setMaxWidth(160);
        return preview;
    }

    private static String oneLine(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String first = "";
        boolean more = false;
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (first.isEmpty()) {
                first = trimmed;
                continue;
            }
            more = true;
            break;
        }
        if (!more || first.endsWith("...") || first.endsWith("…")) {
            return first;
        }
        return first + "...";
    }

    private Button groupRow(Room room) {
        Label name = new Label(room.name);
        name.getStyleClass().add("row-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMinWidth(0);
        name.setMaxWidth(150);
        Label preview = previewLabel(room.preview);
        Label time = new Label(TimeText.list(room.time));
        time.getStyleClass().add("row-time");
        VBox text = new VBox(2, name, preview);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox graphic = new HBox(8, faces(room), text, time);
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button();
        button.setGraphic(graphic);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("session-row");
        if (room.id.equals(selectedGroup) && !contacts) {
            button.getStyleClass().add("selected");
        }
        button.setOnAction(event -> openGroup(room.id));
        return button;
    }

    private StackPane faces(Room room) {
        HBox row = faceRow(room);
        hug(row);
        StackPane cluster = new StackPane(row);
        hug(cluster);
        if (room.unread > 0) {
            Label badge = new Label(room.unread > 99 ? "99+" : Integer.toString(room.unread));
            badge.getStyleClass().add("count-badge");
            StackPane.setAlignment(badge, Pos.TOP_RIGHT);
            cluster.getChildren().add(badge);
        }
        return faceSlot(cluster);
    }

    private HBox faceRow(Room room) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER);
        List<GroupMember> members = room.members;
        int count = members.size();
        int shown = count > 2 ? 2 : count;
        double size = FACE_SIZE;
        for (int index = 0; index < shown; index++) {
            GroupMember member = members.get(index);
            Portrait portrait = new Portrait(member.username(), member.color(), member.avatar(), size);
            portrait.hideDot();
            if (index > 0) {
                HBox.setMargin(portrait, new Insets(0, 0, 0, -FACE_OVERLAP));
            }
            row.getChildren().add(portrait);
        }
        if (count > shown) {
            StackPane more = moreFace(count - shown);
            HBox.setMargin(more, new Insets(0, 0, 0, -FACE_OVERLAP));
            row.getChildren().add(more);
        }
        return row;
    }

    private StackPane moreFace(int extra) {
        Label text = new Label(extra > 99 ? "99+" : "+" + extra);
        text.getStyleClass().add("face-more-text");
        StackPane circle = new StackPane(text);
        circle.getStyleClass().add("face-more");
        circle.setMinSize(FACE_SIZE, FACE_SIZE);
        circle.setPrefSize(FACE_SIZE, FACE_SIZE);
        circle.setMaxSize(FACE_SIZE, FACE_SIZE);
        return circle;
    }

    private StackPane faceSlot(Node content) {
        StackPane slot = new StackPane(content);
        slot.setMinSize(LIST_SLOT, FACE_HEIGHT);
        slot.setPrefSize(LIST_SLOT, FACE_HEIGHT);
        slot.setMaxSize(LIST_SLOT, FACE_HEIGHT);
        slot.setAlignment(Pos.CENTER);
        return slot;
    }

    private void lockSlot(StackPane slot) {
        slot.setMinSize(FACE_SLOT, FACE_HEIGHT);
        slot.setPrefSize(FACE_SLOT, FACE_HEIGHT);
        slot.setMaxSize(FACE_SLOT, FACE_HEIGHT);
        slot.setAlignment(Pos.CENTER);
    }

    private static void hug(Region node) {
        double width = Math.max(node.prefWidth(-1), node.minWidth(-1));
        double height = Math.max(node.prefHeight(-1), node.minHeight(-1));
        node.setMinSize(width, height);
        node.setPrefSize(width, height);
        node.setMaxSize(width, height);
    }

    private Button contactRow(Person person, String subtitle) {
        Portrait portrait = new Portrait(person.username, person.color, person.avatar, 40);
        portrait.setOnline(person.online);
        Label name = new Label(person.username);
        name.getStyleClass().add("row-name");
        VBox text = new VBox(2, name);
        if (!subtitle.isEmpty()) {
            Label sub = new Label(subtitle);
            sub.getStyleClass().add("row-preview");
            text.getChildren().add(sub);
        }
        HBox graphic = new HBox(8, faceSlot(portrait), text);
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button();
        button.setGraphic(graphic);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("session-row");
        if (subtitle.isEmpty()) {
            if (person.username.equals(contactName)) {
                button.getStyleClass().add("selected");
            }
            button.setOnAction(event -> {
                if (!person.username.equals(contactName)) {
                    Motion.fade(contactPane);
                }
                contactName = person.username;
                renderLists();
                renderContact();
            });
        } else {
            button.setOnAction(event -> openPerson(person.username));
        }
        return button;
    }

    private Button rowButton(String username, HBox graphic) {
        Button button = new Button();
        button.setGraphic(graphic);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("session-row");
        if (username.equals(selected) && !contacts) {
            button.getStyleClass().add("selected");
        }
        button.setOnAction(event -> openPerson(username));
        return button;
    }

    private Label section(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section");
        return label;
    }

    private static StackPane addIcon() {
        SVGPath path = new SVGPath();
        path.setContent(ADD_ICON);
        path.getStyleClass().add("add-icon");
        path.setMouseTransparent(true);
        StackPane box = new StackPane(path);
        box.setMinSize(16, 16);
        box.setPrefSize(16, 16);
        box.setMaxSize(16, 16);
        box.setMouseTransparent(true);
        return box;
    }

    private static Region endedRule() {
        Region line = new Region();
        line.getStyleClass().add("ended-rule");
        line.setMinWidth(0);
        line.setMinHeight(1);
        line.setPrefHeight(1);
        line.setMaxHeight(1);
        return line;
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
        path.setMouseTransparent(true);
        StackPane box = new StackPane(path);
        box.setMinSize(26, 26);
        box.setPrefSize(26, 26);
        box.setMaxSize(26, 26);
        box.setMouseTransparent(true);
        return box;
    }

    private static StackPane toolIcon(String content) {
        SVGPath path = new SVGPath();
        path.setContent(content);
        path.getStyleClass().add("tool-icon");
        path.setMouseTransparent(true);
        StackPane box = new StackPane(path);
        box.setMinSize(20, 20);
        box.setPrefSize(20, 20);
        box.setMaxSize(20, 20);
        box.setMouseTransparent(true);
        return box;
    }

    private static StackPane railIcon(String content) {
        SVGPath path = new SVGPath();
        path.setContent(content);
        path.getStyleClass().add("rail-icon");
        path.setMouseTransparent(true);
        StackPane box = new StackPane(path);
        box.setMinSize(22, 22);
        box.setPrefSize(22, 22);
        box.setMaxSize(22, 22);
        box.setMouseTransparent(true);
        return box;
    }

    private StackPane badgeButton(Button button, Label badge) {
        StackPane stack = new StackPane(button, badge);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        button.setMaxWidth(Double.MAX_VALUE);
        return stack;
    }

    private void styleBadge(Label badge) {
        badge.getStyleClass().add("count-badge");
        badge.setVisible(false);
        badge.setManaged(false);
    }

    private void setBadge(Label badge, int count) {
        if (count <= 0) {
            badge.setVisible(false);
            badge.setManaged(false);
            return;
        }
        badge.setText(count > 99 ? "99+" : Integer.toString(count));
        badge.setVisible(true);
        badge.setManaged(true);
    }

    private Item find(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (Item item : items) {
            if (id.equals(item.record.id())) {
                return item;
            }
        }
        for (CachedThread cached : historyCache.values()) {
            for (Item item : cached.messages()) {
                if (id.equals(item.record.id())) {
                    return item;
                }
            }
        }
        return null;
    }

    private ChatRecord lastRecord() {
        if (items.isEmpty()) {
            return null;
        }
        return items.get(items.size() - 1).record;
    }

    private String peerOf(ChatRecord record) {
        if (self.equals(record.from())) {
            return record.to();
        }
        return record.from();
    }

    private static Person person(Map<String, Person> map, String username) {
        Person person = map.get(username);
        if (person != null) {
            return person;
        }
        Person created = new Person(username);
        map.put(username, created);
        return created;
    }

    private static boolean matches(Person person, String needle) {
        if (needle.isEmpty()) {
            return true;
        }
        return person.username.toLowerCase(Locale.ROOT).contains(needle);
    }

    private Region listSplit() {
        Region line = new Region();
        line.getStyleClass().add("list-split");
        line.setMinHeight(1);
        line.setPrefHeight(1);
        line.setMaxHeight(1);
        line.setMaxWidth(Double.MAX_VALUE);
        return line;
    }

    private static Comparator<Listed> listOrder() {
        return (left, right) -> {
            if (left.group != right.group) {
                return left.group ? -1 : 1;
            }
            if (left.time == 0 && right.time == 0) {
                return left.key.compareTo(right.key);
            }
            if (left.time == 0) {
                return 1;
            }
            if (right.time == 0) {
                return -1;
            }
            int byTime = Long.compare(right.time, left.time);
            if (byTime != 0) {
                return byTime;
            }
            return left.key.compareTo(right.key);
        };
    }

    private static ChatRecord copy(ChatRecord was, long time, String fileStatus, boolean read) {
        return new ChatRecord(was.id(), was.from(), was.to(), time, was.kind(), was.body(), was.filename(),
                was.length(), fileStatus, read, was.quote(), was.pieceQuotes());
    }

    private HBox pack(Node bubble, Node meta, String from, String id, String kind, boolean dots) {
        boolean right = self.equals(from);
        // A receipt may rebuild this row mid-animation. Keep the moving block, but refresh its contents.
        VBox block = arrivingMessages.get(id);
        if (block == null) {
            block = new VBox(4);
        }
        block.getChildren().setAll(bubble, meta);
        block.setFillWidth(false);
        block.setAlignment(right ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        HBox row = new HBox(8);
        row.setMaxWidth(Double.MAX_VALUE);
        Portrait portrait = messageFace(from, dots);
        if (right) {
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            row.getChildren().addAll(spacer, block, portrait);
            row.setAlignment(Pos.TOP_RIGHT);
        } else {
            Label name = new Label(from == null ? "" : from);
            name.getStyleClass().add("peer-name");
            VBox body = new VBox(3, name, block);
            row.getChildren().addAll(portrait, body);
            row.setAlignment(Pos.TOP_LEFT);
        }
        return finishPick(row, pickable(kind) ? id : null);
    }

    private Portrait messageFace(String username, boolean dots) {
        String name = username == null ? "" : username;
        boolean mine = self.equals(name);
        String color = selfColor;
        Avatar avatar = selfAvatar;
        boolean online = true;
        if (!mine) {
            Person person = people.get(name);
            GroupMember member = memberOf(name);
            if (person != null) {
                color = person.color;
                avatar = person.avatar;
                online = person.online;
            } else if (member != null) {
                color = AvatarColors.normalize(member.color());
                avatar = member.avatar();
                online = member.online();
            } else {
                color = AvatarColors.forName(name);
                avatar = Avatar.NONE;
                online = false;
            }
        }
        Portrait portrait = new Portrait(name, color, avatar, 32);
        if (!dots || mine) {
            portrait.hideDot();
        } else {
            portrait.setOnline(online);
        }
        if (mine || isFriend(name)) {
            portrait.setCursor(Cursor.HAND);
            portrait.setOnMouseClicked(event -> {
                if (suppressClick || picking || event.getButton() != MouseButton.PRIMARY || event.isControlDown()) {
                    return;
                }
                event.consume();
                showProfile(portrait, name);
            });
        }
        return portrait;
    }

    private boolean isFriend(String username) {
        Person person = people.get(username);
        return person != null && person.friend;
    }

    private void showProfile(Node origin, String username) {
        if (shell == null) {
            return;
        }
        boolean mine = self.equals(username);
        if (!mine && !isFriend(username)) {
            return;
        }
        Person person = people.get(username);
        String color = mine ? selfColor : person == null ? AvatarColors.forName(username) : person.color;
        Avatar avatar = mine ? selfAvatar : person == null || person.avatar == null ? Avatar.NONE : person.avatar;
        boolean online = mine || (person != null && person.online);
        profileCard.show(origin, username, color, avatar, online, mine,
                () -> {
                    profileCard.hide();
                    closeRecords();
                    openPerson(username);
                },
                () -> actions.unfriend(username));
    }

    private void renderSurface() {
        boolean contactPage = contacts && !accountOpen;
        if (contactPage && !contactPane.isVisible()) {
            Motion.enter(contactPane, 0, 8);
        }
        contactPane.setVisible(contactPage);
        contactPane.setManaged(contactPage);
        if (chatRow != null) {
            boolean showChat = !contactPage && !accountOpen;
            if (showChat && !chatRow.isVisible()) {
                Motion.enter(chatRow, 0, -8);
            }
            chatRow.setVisible(showChat);
            chatRow.setManaged(showChat);
        }
        if (contactPage) {
            renderContact();
        }
    }

    private void renderContact() {
        contactPane.getChildren().clear();
        Person person = people.get(contactName);
        if (person == null || !person.friend) {
            return;
        }
        Portrait portrait = new Portrait(person.username, person.color, person.avatar, 96);
        portrait.setOnline(person.online);
        Label name = new Label(person.username);
        name.getStyleClass().add("contact-name");
        Label state = new Label(person.online ? "在线" : "离线");
        state.getStyleClass().add("thread-status");
        String username = person.username;
        Button message = new Button("发消息");
        message.getStyleClass().add("primary");
        message.setOnAction(event -> {
            profileCard.hide();
            closeRecords();
            openPerson(username);
        });
        Button remove = new Button("删除好友");
        remove.setOnAction(event -> {
            if (!Confirms.ask(window(), "删除好友？", "删除")) {
                return;
            }
            actions.unfriend(username);
        });
        HBox actions = new HBox(8, message, remove);
        actions.setAlignment(Pos.CENTER);
        VBox card = new VBox(12, portrait, name, state, actions);
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(360);
        contactPane.getChildren().add(card);
    }

    private void forwardEach() {
        launchForward(eachOutgoing(pickedIds()), this::exitPick, window());
    }

    private void forwardMerge() {
        List<String> ids = pickedIds();
        String text = mergeText(ids);
        if (text.isEmpty()) {
            return;
        }
        launchForward(List.of(new Outgoing(text, Quote.NONE, mergePieces(ids))), this::exitPick, window());
    }

    private void forwardSingle(String id) {
        launchForward(eachOutgoing(List.of(id)), this::exitPick, window());
    }

    private List<String> pickedIds() {
        List<String> ids = new ArrayList<>();
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (picked.contains(line.id())) {
                    ids.add(line.id());
                }
            }
            return ids;
        }
        for (Item item : items) {
            if (picked.contains(item.record.id())) {
                ids.add(item.record.id());
            }
        }
        return ids;
    }

    private List<Outgoing> eachOutgoing(List<String> ids) {
        List<Outgoing> texts = new ArrayList<>();
        for (String id : ids) {
            Outgoing text = eachOutgoing(id);
            if (text != null && !text.text().isEmpty()) {
                texts.add(text);
            }
        }
        return texts;
    }

    private Outgoing eachOutgoing(String id) {
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (!id.equals(line.id()) || !pickable(line.kind())) {
                    continue;
                }
                String body = eachBody(line.kind(), line.body(), line.filename());
                String pieces = Transcript.parse(body) != null ? line.pieceQuotes() : "";
                return new Outgoing(body, line.quote(), pieces);
            }
            return null;
        }
        for (Item item : items) {
            ChatRecord record = item.record;
            if (!id.equals(record.id()) || !pickable(record.kind())) {
                continue;
            }
            String body = eachBody(record.kind(), record.body(), record.filename());
            String pieces = Transcript.parse(body) != null ? record.pieceQuotes() : "";
            return new Outgoing(body, record.quote(), pieces);
        }
        return null;
    }

    private String copyText(List<String> ids) {
        List<String> blocks = new ArrayList<>();
        for (String id : ids) {
            String block = copyBlock(id);
            if (block != null) {
                blocks.add(block);
            }
        }
        return String.join("\n\n", blocks);
    }

    private String copyBlock(String id) {
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (!id.equals(line.id()) || !pickable(line.kind())) {
                    continue;
                }
                String body = Quote.above(line.quote(), quoteBody(line.kind(), line.body(), line.filename()));
                return pickBlock(line.from(), line.time(), body);
            }
            return null;
        }
        for (Item item : items) {
            ChatRecord record = item.record;
            if (!id.equals(record.id()) || !pickable(record.kind())) {
                continue;
            }
            String body = Quote.above(record.quote(), quoteBody(record.kind(), record.body(), record.filename()));
            return pickBlock(record.from(), record.time(), body);
        }
        return null;
    }

    private String mergePieces(List<String> ids) {
        List<PieceQuotes.Entry> entries = new ArrayList<>();
        int index = 0;
        for (String id : ids) {
            Quote quote = Quote.NONE;
            String inner = "";
            boolean kept = false;
            if (!selectedGroup.isEmpty()) {
                for (GroupLine line : groupItems) {
                    if (!id.equals(line.id()) || !pickable(line.kind())) {
                        continue;
                    }
                    quote = line.quote();
                    inner = line.pieceQuotes();
                    kept = true;
                    break;
                }
            } else {
                for (Item item : items) {
                    if (!id.equals(item.record.id()) || !pickable(item.record.kind())) {
                        continue;
                    }
                    quote = item.record.quote();
                    inner = item.record.pieceQuotes();
                    kept = true;
                    break;
                }
            }
            if (kept && (quote.present() || (inner != null && !inner.isEmpty()))) {
                entries.add(new PieceQuotes.Entry(index, quote, inner));
            }
            if (kept) {
                index++;
            }
        }
        return PieceQuotes.write(entries);
    }

    private String mergeText(List<String> ids) {
        List<String> blocks = new ArrayList<>();
        for (String id : ids) {
            String block = quoteBlock(id);
            if (block != null) {
                blocks.add(block);
            }
        }
        return String.join("\n\n", blocks);
    }

    private String quoteBlock(String id) {
        if (!selectedGroup.isEmpty()) {
            for (GroupLine line : groupItems) {
                if (!id.equals(line.id()) || !pickable(line.kind())) {
                    continue;
                }
                return pickBlock(line.from(), line.time(), quoteBody(line.kind(), line.body(), line.filename()));
            }
            return null;
        }
        for (Item item : items) {
            ChatRecord record = item.record;
            if (!id.equals(record.id()) || !pickable(record.kind())) {
                continue;
            }
            return pickBlock(record.from(), record.time(), quoteBody(record.kind(), record.body(), record.filename()));
        }
        return null;
    }

    private static String quoteBody(String kind, String body, String filename) {
        if ("file".equals(kind)) {
            String name = filename == null || filename.isEmpty() ? body : filename;
            return Transcript.fileLine(name == null ? "" : name);
        }
        String text = body == null ? "" : body;
        if (Transcript.parse(text) != null) {
            return Transcript.indent(text);
        }
        return text;
    }

    private static String eachBody(String kind, String body, String filename) {
        if ("file".equals(kind)) {
            String name = filename == null || filename.isEmpty() ? body : filename;
            return name == null ? "" : name;
        }
        return body == null ? "" : body;
    }

    private void launchForward(List<Outgoing> texts, Runnable onDone, Window owner) {
        List<Outgoing> live = new ArrayList<>();
        if (texts != null) {
            for (Outgoing text : texts) {
                if (text != null && text.text() != null && !text.text().isEmpty()) {
                    live.add(text);
                }
            }
        }
        if (live.isEmpty()) {
            return;
        }
        Window parent = owner == null ? window() : owner;
        if (parent == null) {
            return;
        }
        forwardTexts = live;
        forwardDone = onDone;
        if (forwardWindow == null) {
            forwardWindow = new ForwardWindow();
        }
        forwardWindow.show(parent, forwardTargets(), this::dispatchForward);
    }

    private List<ForwardWindow.Target> forwardTargets() {
        List<ForwardWindow.Target> targets = new ArrayList<>();
        for (Person person : people.values()) {
            if (person.friend) {
                targets.add(new ForwardWindow.Target(false, person.username, person.username, person.color,
                        person.avatar == null ? Avatar.NONE : person.avatar, person.online, List.of()));
            }
        }
        for (Room room : rooms.values()) {
            if (!room.disbanded) {
                List<ForwardWindow.Face> faces = new ArrayList<>();
                for (GroupMember member : room.members) {
                    Avatar avatar = member.avatar() == null ? Avatar.NONE : member.avatar();
                    faces.add(new ForwardWindow.Face(member.username(), member.color(), avatar));
                }
                targets.add(new ForwardWindow.Target(true, room.id, room.name, AvatarColors.forName(room.name),
                        Avatar.NONE, false, faces));
            }
        }
        targets.sort(Comparator.comparing(ForwardWindow.Target::group).reversed()
                .thenComparing(ForwardWindow.Target::label));
        return targets;
    }

    private void dispatchForward(List<ForwardWindow.Target> targets) {
        forwardPending.clear();
        forwardAlerted.clear();
        forwardOk = 0;
        List<Outgoing> texts = forwardTexts == null ? List.of() : forwardTexts;
        if (targets == null) {
            return;
        }
        for (ForwardWindow.Target target : targets) {
            String key = (target.group() ? "g:" : "u:") + target.id();
            for (Outgoing text : texts) {
                String id = UUID.randomUUID().toString();
                forwardPending.put(id, new ForwardShot(key, text.text()));
                if (target.group()) {
                    actions.sendGroup(target.id(), text.text(), id, text.quote(), text.pieces());
                } else {
                    if (target.id().equals(selected) && selectedGroup.isEmpty()) {
                        place(new ChatRecord(id, self, target.id(), System.currentTimeMillis(), "text", text.text(),
                                "", 0L, "", false, text.quote(), text.pieces()), false, false);
                    }
                    actions.sendText(target.id(), text.text(), id, text.quote(), text.pieces());
                }
            }
        }
    }

    private void settleForward(String id, boolean ok, boolean alert) {
        if (id == null) {
            return;
        }
        ForwardShot shot = forwardPending.remove(id);
        if (shot == null) {
            return;
        }
        if (ok) {
            forwardOk++;
            noteForwardPreview(shot);
        } else if (alert && forwardAlerted.add(shot.key())) {
            Alerts.show("未送达");
        }
        if (!forwardPending.isEmpty()) {
            return;
        }
        Runnable done = forwardDone;
        forwardDone = null;
        if (forwardOk > 0 && done != null) {
            done.run();
        }
    }

    private void noteForwardPreview(ForwardShot shot) {
        if (shot.key() == null || shot.key().length() < 3) {
            return;
        }
        if (shot.key().startsWith("u:")) {
            String username = shot.key().substring(2);
            if (username.equals(selected) && selectedGroup.isEmpty()) {
                return;
            }
            Person person = people.get(username);
            if (person == null) {
                return;
            }
            person.preview = ChatTexts.preview("text", shot.text(), "", true);
            person.time = System.currentTimeMillis();
            renderLists();
            return;
        }
        if (!shot.key().startsWith("g:")) {
            return;
        }
        Room room = rooms.get(shot.key().substring(2));
        if (room == null) {
            return;
        }
        room.preview = ChatTexts.preview("text", shot.text(), "", true);
        room.time = System.currentTimeMillis();
        renderLists();
    }

    public void deliverForward(List<GroupLine> lines) {
        if (lines == null) {
            return;
        }
        for (GroupLine line : lines) {
            settleForward(line.id(), true, false);
        }
    }

    public void failForward(String id) {
        settleForward(id, false, false);
    }

    public void dropFriend(String username) {
        Person person = people.get(username);
        profileCard.hideIf(username);
        for (RecordWindow window : records) {
            window.hideProfile(username);
        }
        if (person == null) {
            return;
        }
        person.friend = false;
        if ((person.preview == null || person.preview.isEmpty()) && person.time <= 0 && !person.incoming) {
            people.remove(username);
            if (username.equals(selected)) {
                cancelHistoryPage();
                selected = "";
                items.clear();
                leavePick();
            }
        }
        if (username.equals(contactName)) {
            contactName = "";
        }
        renderRail();
        renderLists();
        renderHeader();
        renderComposer();
        renderMessages(false);
        repaintRecords();
    }

    private void openRecord(Transcript transcript, String pieceQuotes, Window owner) {
        if (transcript == null) {
            return;
        }
        Window parent = owner == null ? window() : owner;
        RecordWindow window = new RecordWindow(parent, transcript, pieceQuotes, recordHost());
        records.add(window);
        window.setOnHidden(() -> records.remove(window));
        window.show();
    }

    private RecordWindow.Host recordHost() {
        return new RecordWindow.Host() {
            @Override
            public String selfName() {
                return self;
            }

            @Override
            public boolean friend(String username) {
                return isFriend(username);
            }

            @Override
            public boolean online(String username) {
                if (self.equals(username)) {
                    return true;
                }
                Person person = people.get(username);
                return person != null && person.online;
            }

            @Override
            public String color(String username) {
                if (self.equals(username)) {
                    return selfColor;
                }
                Person person = people.get(username);
                if (person != null) {
                    return person.color;
                }
                return AvatarColors.forName(username);
            }

            @Override
            public Avatar avatar(String username) {
                if (self.equals(username)) {
                    return selfAvatar;
                }
                Person person = people.get(username);
                if (person != null && person.avatar != null) {
                    return person.avatar;
                }
                return Avatar.NONE;
            }

            @Override
            public void openChat(String username) {
                profileCard.hide();
                closeRecords();
                openPerson(username);
            }

            @Override
            public void removeFriend(String username) {
                actions.unfriend(username);
            }

            @Override
            public void forward(List<Outgoing> texts, Window owner, Runnable onDone) {
                launchForward(texts, onDone, owner);
            }

            @Override
            public void openNested(Transcript transcript, String pieceQuotes, Window owner) {
                openRecord(transcript, pieceQuotes, owner);
            }
        };
    }

    private void closeRecords() {
        List<RecordWindow> open = new ArrayList<>(records);
        for (RecordWindow window : open) {
            window.close();
        }
    }

    private void repaintRecords() {
        for (RecordWindow window : records) {
            window.repaint();
        }
    }

    private Window window() {
        if (thread.getScene() == null) {
            return null;
        }
        return thread.getScene().getWindow();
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
        if (ext.isEmpty()) {
            return "FILE";
        }
        if (ext.length() > 4) {
            ext = ext.substring(0, 4);
        }
        return ext.toUpperCase(Locale.ROOT);
    }

    private record ForwardShot(String key, String text) {
    }

    private static final class Listed {
        private final String key;
        private final long time;
        private final boolean group;

        private Listed(String key, String preview, long time, boolean group) {
            this.key = key;
            this.time = time;
            this.group = group;
        }
    }

    private static final class Room {
        private final String id;
        private final String name;
        private final String role;
        private final boolean disbanded;
        private String preview;
        private long time;
        private int unread;
        private final List<GroupMember> members;

        private Room(GroupView group) {
            id = group.id();
            name = group.name();
            role = group.role();
            disbanded = group.disbanded();
            preview = group.preview();
            time = group.time();
            unread = group.unread();
            members = new ArrayList<>(group.members());
        }

        private boolean setOnline(String username, boolean online) {
            for (int i = 0; i < members.size(); i++) {
                GroupMember member = members.get(i);
                if (!username.equals(member.username()) || member.online() == online) {
                    continue;
                }
                members.set(i, new GroupMember(member.username(), member.role(), online, member.color(), member.avatar()));
                return true;
            }
            return false;
        }

        private GroupView toView() {
            return new GroupView(id, name, role, disbanded, preview, time, unread, members);
        }
    }

    private static final class Person {
        private final String username;
        private String color = "#3D5A80";
        private Avatar avatar = Avatar.NONE;
        private boolean online;
        private boolean friend;
        private boolean incoming;
        private String preview = "";
        private long time;
        private int unread;

        private Person(String username) {
            this.username = username;
        }
    }

    private static final class Item {
        private ChatRecord record;
        private boolean undelivered;
        private boolean pending;

        private Item(ChatRecord record, boolean undelivered) {
            this.record = record;
            this.undelivered = undelivered;
        }
    }
}

interface ShellActions {
    void refresh();

    void exit();

    void showAddFriend();

    void showCreateGroup();

    void showInvite(String groupId);

    void addFriend(String username);

    void loadGroup(String groupId);

    void sendGroup(String groupId, String text, String id, Quote quote, String pieces);

    void renameGroup(String groupId, String name);

    void acceptGroup(String groupId);

    void rejectGroup(String groupId);

    void leaveGroup(String groupId);

    void kickGroup(String groupId, String username);

    void adminGroup(String groupId, String username, boolean admin);

    void disbandGroup(String groupId);

    void hideGroup(String groupId);

    void showReaders(String messageId);

    void open(String username);

    boolean supportsHistoryPages();

    void historyPage(HistoryPage.Request request);

    void sendText(String to, String text, String id, Quote quote, String pieces);

    void sendFile(String to, File file, String id, Quote quote);

    void sendGroupFile(String groupId, File file, String id, Quote quote);

    void cancelFile(String id);

    void showFileStates(String id);

    void receiveFile(String from, String filename, long length, String id);

    void accept(String username);

    void reject(String username);

    void markRead(String username);

    void markGroupRead(String groupId);

    void unfriend(String username);

    void hideMessage(String id);

    void recallMessage(String id);

    void hideGroupMessage(String groupId, String id);

    void recallGroupMessage(String groupId, String id);

    void changePassword(String oldPassword, String newPassword);

    void uploadAvatar(String mime, String data);

    void clearAvatar();
}
