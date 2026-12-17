package chat.client.ui;

import chat.protocol.Avatar;
import chat.protocol.ChatRecord;
import chat.protocol.GroupLine;
import chat.protocol.GroupView;
import chat.protocol.HistoryPage;
import chat.protocol.PersonView;
import chat.protocol.Quote;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class MainViewTest {
    private final List<String> reads = new ArrayList<>();
    private HistoryPage.Request request;
    private MainView view;
    private Parent root;

    @BeforeAll
    static void startToolkit() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException alreadyStarted) {
            // Another test already initialized the shared JavaFX toolkit.
        }
    }

    private void onFxThread(Runnable test) throws Exception {
        var task = new FutureTask<Void>(() -> {
            ShellActions actions = (ShellActions) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{ShellActions.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "supportsHistoryPages" -> { return true; }
                            case "historyPage" -> request = (HistoryPage.Request) args[0];
                            case "markRead", "markGroupRead" -> reads.add((String) args[0]);
                            default -> fail("Unexpected action: " + method);
                        }
                        return null;
                    });
            view = new MainView(actions, "Alice", "");
            root = view.root();
            view.apply("", Avatar.NONE, List.of(new PersonView("Bob", true, "", Avatar.NONE)),
                    List.of(), List.of(), List.of());
            view.putGroup(new GroupView("room", "Room", "member", false, "", 0, 0, List.of()));
            test.run();
        }, null);
        Platform.runLater(task);
        task.get(10, TimeUnit.SECONDS);
    }

    @Test
    void onlyTheCurrentSuccessfullyLoadedPageMarksItsConversationRead() throws Exception {
        onFxThread(() -> {
            view.openPerson("Bob");
            HistoryPage.Request stale = request;
            view.openGroup("room");
            view.showHistoryPage(latest(stale));
            assertTrue(reads.isEmpty());
            view.showHistoryPage(latest(request));
            assertEquals(List.of("room"), reads);

            tab("联系人").fire();
            var incoming = new GroupLine("new", "Bob", 50, "text", "Hello", "", 0);
            view.appendGroupLines("room", List.of(incoming));
            assertEquals(List.of("room"), reads);
            tab("消息").fire();
            assertEquals(List.of("room", "room"), reads);
        });
    }

    @Test
    void incomingMessagesStayUnreadOnContactsAndOlderPages() throws Exception {
        onFxThread(() -> {
            view.openPerson("Bob");
            var quoted = new ChatRecord("new", "Bob", "Alice", 5, "text", "Reply", "", 0, "", false,
                    Quote.of("original", "Alice", "Hello"), "");
            view.showHistoryPage(new HistoryPage.Reply(request.ticket(), "Bob", false, true, true,
                    true, false, List.of(quoted), List.of()));
            reads.clear();
            tab("联系人").fire();
            view.incoming(message("one"));
            assertTrue(reads.isEmpty());
            assertTrue(tab("消息").getParent().lookup(".count-badge").isVisible());
            tab("消息").fire();
            assertEquals(List.of("Bob"), reads);
            assertFalse(tab("消息").getParent().lookup(".count-badge").isVisible());

            reads.clear();
            var strip = messageRows().lookup(".quote-strip");
            strip.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, false, false, false, null));
            assertEquals(HistoryPage.Mode.AROUND, request.mode());
            view.showHistoryPage(new HistoryPage.Reply(request.ticket(), "Bob", false, true, true,
                    false, true, List.of(message("original")), List.of()));
            view.incoming(message("two"));
            assertTrue(reads.isEmpty());
            ((Button) root.lookup(".history-action")).fire();
            view.showHistoryPage(latest(request));
            assertEquals(List.of("Bob"), reads);
        });
    }

    @Test
    void deletingTheLastVisibleRowStillAllowsAccessToEarlierPages() throws Exception {
        onFxThread(() -> {
            view.openPerson("Bob");
            view.showHistoryPage(new HistoryPage.Reply(request.ticket(), "Bob", false, true, true,
                    true, false, List.of(message("last")), List.of()));
            view.hideResult("last", true, "");
            assertEquals(HistoryPage.Mode.BEFORE, request.mode());
            assertEquals("last", request.anchor());
            assertEquals(10, request.time());
            view.showHistoryPage(new HistoryPage.Reply(request.ticket(), "Bob", false, true, true,
                    false, false, List.of(message("earlier")), List.of()));
            assertEquals("earlier", messageRows().getChildrenUnmodifiable().getFirst().getProperties().get("msg"));
        });
    }

    @Test
    void recallingAnOlderGroupMessageDoesNotAppendItAfterTheLatestMessage() throws Exception {
        onFxThread(() -> {
            view.openGroup("room");
            var latest = new GroupLine("latest", "Bob", 50, "text", "Hello", "", 0);
            view.appendGroupLines("room", List.of(new GroupLine("earliest", "Bob", 1, "recall", "", "", 0)));
            view.showHistoryPage(new HistoryPage.Reply(request.ticket(), "room", true, true, true,
                    true, false, List.of(), List.of(latest)));
            view.appendGroupLines("room", List.of(new GroupLine("old", "Bob", 2, "recall", "", "", 0)));
            var rows = messageRows().getChildrenUnmodifiable();
            assertEquals(List.of("latest"), rows.stream().map(row -> row.getProperties().get("msg")).toList());
        });
    }

    @Test
    void switchingBetweenGroupAndPrivateChatKeepsDraftsSeparate() throws Exception {
        onFxThread(() -> {
            TextArea input = (TextArea) root.lookup(".compose-input");
            view.openPerson("Bob");
            input.setText("private draft");
            view.openGroup("room");
            assertEquals("", input.getText());
            input.setText("group draft");
            view.openPerson("Bob");
            assertEquals("private draft", input.getText());
            view.openGroup("room");
            assertEquals("group draft", input.getText());
            view.showHistoryPage(latest(request));
        });
    }

    private Parent messageRows() {
        var scroll = (ScrollPane) root.lookup(".history-action").getParent().getChildrenUnmodifiable().getFirst();
        return (Parent) scroll.getContent();
    }

    private Button tab(String name) {
        return root.lookupAll(".rail-button").stream().filter(node -> name.equals(node.getAccessibleText()))
                .map(Button.class::cast).findFirst().orElseThrow();
    }

    private static ChatRecord message(String id) {
        return new ChatRecord(id, "Bob", "Alice", 10, "text", "Hello", "", 0, "", false);
    }

    private static HistoryPage.Reply latest(HistoryPage.Request request) {
        return new HistoryPage.Reply(request.ticket(), request.conversation(), request.group(), true, true,
                false, false, List.of(), List.of());
    }
}
