package qq.client.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import qq.client.ClientSession;
import qq.client.MessageText;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ChatView {
    private final ClientSession session;
    private final String peer;
    private final Stage stage = new Stage();
    private final TextArea messages = new TextArea();
    private final TextField input = new TextField();
    private final Button send = new Button("发送");
    private final Button sendFile = new Button("发送文件");
    private final Button cancel = new Button("取消");
    private final List<String> lines = new ArrayList<>();
    private final Map<String, Integer> ownIndex = new HashMap<>();

    public ChatView(ClientSession session, String peer) {
        this.session = session;
        this.peer = peer;
        send.getStyleClass().add("primary");
        sendFile.getStyleClass().add("primary");
        send.setOnAction(event -> sendText());
        input.setOnAction(event -> sendText());
        sendFile.setOnAction(event -> chooseFile());
        cancel.setOnAction(event -> cancelFile());
        setWaiting(false);
        messages.setEditable(false);
        messages.setWrapText(true);
        stage.setTitle("您和" + peer + "正在聊天");
        stage.setScene(Styles.scene(root(), 520, 460));
    }

    public void whenClosed(Runnable onClose) {
        stage.setOnCloseRequest(event -> onClose.run());
    }

    public void show() {
        stage.show();
        stage.toFront();
        input.requestFocus();
    }

    public void focus() {
        show();
        stage.requestFocus();
    }

    public void closeWindow() {
        stage.close();
    }

    public void appendLines(List<String> pending) {
        if (pending == null || pending.isEmpty()) {
            return;
        }
        lines.addAll(pending);
        paint();
    }

    public void appendLine(String line) {
        lines.add(line);
        paint();
    }

    public void markUndelivered(String id) {
        Integer index = ownIndex.get(id);
        if (index == null || index < 0 || index >= lines.size()) {
            return;
        }
        String current = lines.get(index);
        if (current.endsWith(" 未送达")) {
            return;
        }
        lines.set(index, current + " 未送达");
        paint();
    }

    public void setWaiting(boolean waiting) {
        cancel.setVisible(waiting);
        cancel.setManaged(waiting);
    }

    private VBox root() {
        VBox.setVgrow(messages, Priority.ALWAYS);
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox inputRow = new HBox(8, input, send);
        HBox fileRow = new HBox(8, sendFile, cancel);
        VBox box = new VBox(8, messages, inputRow, fileRow);
        box.setPadding(new Insets(12));
        return box;
    }

    private void paint() {
        messages.setText(String.join("\n", lines));
        messages.positionCaret(messages.getLength());
    }

    private void sendText() {
        String text = input.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        String body = text.trim();
        String id = UUID.randomUUID().toString();
        ownIndex.put(id, lines.size());
        lines.add(MessageText.format(System.currentTimeMillis(), session.selfName(), body));
        paint();
        input.clear();
        session.sendChat(peer, body, id);
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("发送文件");
        File file = chooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        if (session.offerFile(peer, file)) {
            setWaiting(true);
        }
    }

    private void cancelFile() {
        setWaiting(false);
        session.cancelOffer(peer);
    }
}
