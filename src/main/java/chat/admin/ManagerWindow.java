package chat.admin;

import chat.admin.ServiceStack.Service;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.StringJoiner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

public final class ManagerWindow extends Application {
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("chat-server-manager").factory());
    private final EnumMap<Service, Label> states = new EnumMap<>(Service.class);
    private final EnumMap<Service, TextArea> logs = new EnumMap<>(Service.class);
    private final Label notice = new Label();
    private final TextField search = new TextField();
    private final TabPane logTabs = new TabPane();
    private final Button start = new Button("启动整套服务");
    private final Button stop = new Button("停止");
    private final Button restart = new Button("重启");
    private final Button settingsButton = new Button("配置");
    private Stage stage;
    private Timeline refreshTimer;
    private Path data;
    private Path settingsFile;
    private ManagerLog logStore;
    private FileChannel lockChannel;
    private FileLock lock;
    private Session session;
    private boolean busy;
    private boolean refreshing;
    private boolean closing;

    private record Session(ManagerSettings settings, WindowsServices services, ServiceStack stack) {}

    @Override
    public void start(Stage screen) throws IOException {
        stage = screen;
        String defaultDirectory = Path.of(System.getenv("LOCALAPPDATA"), "ChatServerManager").toString();
        data = Files.createDirectories(Path.of(System.getProperty("chat.manager.directory", defaultDirectory)));
        lockChannel = FileChannel.open(data.resolve("manager.lock"), CREATE, WRITE);
        lock = lockChannel.tryLock();
        if (lock == null) {
            alert("管理器已打开", "请使用已经打开的管理窗口。");
            Platform.exit();
            return;
        }
        settingsFile = data.resolve("settings.properties");
        logStore = new ManagerLog(data.resolve("logs"));
        logStore.expire();
        setSettings(ManagerSettings.load(settingsFile));

        Label heading = new Label("Chat 服务器管理器");
        heading.getStyleClass().add("manager-heading");
        var titleRow = new HBox(7, heading);
        titleRow.setAlignment(Pos.BOTTOM_LEFT);
        try (var resource = ManagerWindow.class.getResourceAsStream("/server-manager-version.txt")) {
            if (resource != null) {
                String version = new String(resource.readAllBytes(), StandardCharsets.UTF_8).strip();
                if (!version.isEmpty() && !version.startsWith("${")) {
                    Label versionLabel = new Label("v" + version);
                    versionLabel.getStyleClass().add("manager-version");
                    titleRow.getChildren().add(versionLabel);
                }
            }
        }
        var statuses = new HBox(12);
        for (Service service : Service.values()) {
            var title = new Label(service.label);
            title.getStyleClass().add("manager-card-label");
            var state = new Label("检测中");
            state.getStyleClass().add("manager-state");
            states.put(service, state);
            var card = new VBox(5, title, state);
            card.getStyleClass().add("manager-card");
            card.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(card, Priority.ALWAYS);
            statuses.getChildren().add(card);

            TextArea log = new TextArea();
            log.setEditable(false);
            log.setWrapText(false);
            log.setPromptText("暂无日志");
            log.getStyleClass().add("manager-log");
            logs.put(service, log);
            var tab = new Tab(service.label + "日志", log);
            tab.setUserData(service);
            logTabs.getTabs().add(tab);
        }
        notice.setWrapText(true);
        notice.getStyleClass().add("manager-notice");
        start.getStyleClass().add("manager-start");
        var controls = new HBox(8, start, stop, restart, settingsButton);
        controls.setAlignment(Pos.CENTER_LEFT);
        var top = new VBox(13, titleRow, statuses, controls, notice);
        start.setOnAction(event -> startServices());
        stop.setOnAction(event -> {
            if (confirm("停止全部服务", stopMessage("停止后，云端聊天会断开。"))) {
                runOperation("正在停止服务…", "整套服务已停止。", session.stack()::stop, false);
            }
        });
        restart.setOnAction(event -> {
            if (confirm("重启全部服务", stopMessage("重启期间，云端聊天会短暂断开。"))) {
                runOperation("正在重启服务…", "服务已重启，云端连接检测通过。", session.stack()::restart, false);
            }
        });
        settingsButton.setOnAction(event -> editSettings());

        search.setPromptText("搜索当前日志");
        search.getStyleClass().add("manager-search");
        logTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        logTabs.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> refresh());
        search.setOnAction(event -> refresh());
        search.textProperty().addListener((obs, oldText, newText) -> refresh());
        var journal = new VBox(9, search, logTabs);
        VBox.setVgrow(logTabs, Priority.ALWAYS);
        var layout = new BorderPane(journal);
        layout.setTop(top);
        layout.setPadding(new Insets(20));
        BorderPane.setMargin(journal, new Insets(16, 0, 0, 0));
        var scene = new Scene(layout, 860, 580);
        scene.getStylesheets().add(getClass().getResource("/server-manager.css").toExternalForm());
        stage.setTitle("Chat 服务器管理器");
        stage.setMinWidth(640);
        stage.setMinHeight(460);
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            if (!closing) {
                event.consume();
                closeManager();
            }
        });
        stage.show();

        refreshTimer = new Timeline(new KeyFrame(Duration.seconds(4), event -> refresh()));
        refreshTimer.setCycleCount(Timeline.INDEFINITE);
        refreshTimer.play();
        updateButtons();
        refresh();
    }

    private void setSettings(ManagerSettings value) {
        var services = new WindowsServices(value, logStore, data);
        session = new Session(value, services, new ServiceStack(services));
    }

    private void startServices() {
        try {
            session.settings().validate();
        } catch (IOException | IllegalArgumentException ex) {
            alert("请检查配置", ex.getMessage());
            return;
        }
        if (!session.stack().claimed() && !confirm("启动整套服务",
                "确认已在维护窗口停止手动启动的 Chat 和 SakuraLauncher 中对应的旧隧道，并关闭该隧道的自动启动。\n\n"
                        + "管理器将接管已配置的 MySQL、Chat 和隧道。")) {
            return;
        }
        runOperation("正在依次启动 MySQL、Chat 和樱花隧道…",
                "整套服务已启动，云端连接检测通过。", session.stack()::start, false);
    }

    private void runOperation(String inProgress, String success, Operation operation, boolean closeAfter) {
        if (busy) {
            return;
        }
        busy = true;
        notice.setText(inProgress);
        updateButtons();
        executor.execute(() -> {
            String failure = null;
            try {
                operation.run();
            } catch (IOException | RuntimeException ex) {
                failure = ex.getMessage() == null ? "操作失败，请查看日志。" : ex.getMessage();
            }
            String result = failure;
            Platform.runLater(() -> {
                busy = false;
                notice.setText(result == null ? success : result);
                updateButtons();
                if (closeAfter && result == null) {
                    exitWindow();
                } else {
                    refresh();
                }
            });
        });
    }

    @FunctionalInterface
    private interface Operation {
        void run() throws IOException;
    }

    private void closeManager() {
        if (busy) {
            notice.setText("当前操作尚未结束，请稍等。");
            return;
        }
        if (!session.stack().claimed()) {
            exitWindow();
        } else if (confirm("停止服务并关闭窗口", stopMessage("确认后停止服务，并关闭管理窗口。"))) {
            runOperation("正在停止服务…", "", session.stack()::stop, true);
        }
    }

    private String stopMessage(String action) {
        var services = new StringJoiner("、");
        for (Service service : session.stack().stopOrder()) {
            services.add(switch (service) {
                case TUNNEL -> service.label + "（ID " + session.settings().tunnelId() + "）";
                case CHAT -> service.label;
                case MYSQL -> session.settings().distribution() + " 中的 MySQL";
            });
        }
        return "将依次停止" + services + "。WSL 发行版会继续运行。\n\n" + action;
    }

    private void exitWindow() {
        closing = true;
        stage.close();
        Platform.exit();
    }

    private void updateButtons() {
        boolean claimed = session.stack().claimed();
        start.setDisable(busy || claimed);
        stop.setDisable(busy || !claimed);
        restart.setDisable(busy || !claimed);
        settingsButton.setDisable(busy || claimed);
    }

    private void refresh() {
        Tab tab = logTabs.getSelectionModel().getSelectedItem();
        if (busy || refreshing || tab == null || closing) {
            return;
        }
        refreshing = true;
        Session current = session;
        Service service = (Service) tab.getUserData();
        String filter = search.getText();
        executor.execute(() -> {
            var snapshot = new EnumMap<Service, String>(Service.class);
            for (Service item : Service.values()) {
                try {
                    String state = current.services().running(item) ? "运行中" : "已停止";
                    if (item == Service.CHAT && current.services().externalChat()) {
                        state = "已有外部进程监听";
                    } else if (item == Service.TUNNEL && !current.stack().claimed() && "已停止".equals(state)) {
                        state = "未接管";
                    }
                    snapshot.put(item, state);
                } catch (IOException | RuntimeException ex) {
                    snapshot.put(item, "状态不可用");
                }
            }
            String journalError = "";
            if (service == Service.MYSQL || current.stack().claimed()) {
                try {
                    current.services().syncMysqlJournal();
                } catch (IOException | RuntimeException ex) {
                    journalError = "暂时无法同步 MySQL 日志。\n";
                }
            }
            String text;
            try {
                text = (service == Service.MYSQL ? journalError : "") + logStore.read(service, filter);
            } catch (IOException ex) {
                text = "无法读取本地日志。";
            }
            String content = text;
            Platform.runLater(() -> {
                refreshing = false;
                if (current != session || tab != logTabs.getSelectionModel().getSelectedItem()
                        || !filter.equals(search.getText())) {
                    refresh();
                    return;
                }
                snapshot.forEach((item, state) -> states.get(item).setText(state));
                if (!busy && WindowsServices.EXTERNAL_CHAT_NOTICE.equals(notice.getText())
                        && "已停止".equals(snapshot.get(Service.CHAT))) {
                    notice.setText("6767 已释放，可以重新启动整套服务。");
                }
                TextArea area = logs.get(service);
                if (!content.equals(area.getText())) {
                    boolean followTail = area.getText().isEmpty() || area.getCaretPosition() == area.getLength();
                    int caret = area.getCaretPosition();
                    area.setText(content);
                    area.positionCaret(followTail ? area.getLength() : Math.min(caret, area.getLength()));
                }
            });
        });
    }

    private void editSettings() {
        ManagerSettings old = session.settings();
        var dialog = new Dialog<ButtonType>();
        dialog.initOwner(stage);
        dialog.setTitle("服务器配置");
        var grid = new GridPane();
        grid.setPadding(new Insets(8));
        grid.setHgap(10);
        grid.setVgap(8);
        var mainColumn = new ColumnConstraints();
        mainColumn.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(new ColumnConstraints(), mainColumn, new ColumnConstraints());
        TextField distribution = field(grid, 0, "WSL 发行版", old.distribution(), false);
        TextField database = field(grid, 1, "数据库配置", old.database(), true);
        TextField keystore = field(grid, 2, "TLS 密钥库", old.keystore(), true);
        TextField password = field(grid, 3, "TLS 密钥库密码文件", old.keystorePasswordFile(), true);
        TextField frpc = field(grid, 4, "frpc 可执行文件", old.frpc(), true);
        TextField tunnelId = field(grid, 5, "Chat 隧道 ID", old.tunnelId(), false);
        TextField token = field(grid, 6, "樱花访问密钥文件", old.tokenFile(), true);
        TextField address = field(grid, 7, "云端检测地址", old.cloudAddress(), false);
        var save = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().setPrefWidth(650);
        dialog.getDialogPane().lookupButton(save).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            var updated = new ManagerSettings(distribution.getText().strip(), database.getText().strip(),
                    keystore.getText().strip(), password.getText().strip(), frpc.getText().strip(),
                    tunnelId.getText().strip(), token.getText().strip(), address.getText().strip());
            try {
                updated.validate();
                updated.save(settingsFile);
                setSettings(updated);
                notice.setText("配置已保存。");
            } catch (IOException | IllegalArgumentException ex) {
                alert("无法保存配置", ex.getMessage());
                event.consume();
            }
        });
        dialog.showAndWait();
        refresh();
    }

    private TextField field(GridPane grid, int row, String name, String initial, boolean browse) {
        var label = new Label(name);
        var field = new TextField(initial);
        label.setLabelFor(field);
        grid.addRow(row, label, field);
        if (browse) {
            var choose = new Button("选择…");
            choose.setOnAction(event -> {
                var chooser = new FileChooser();
                chooser.setTitle(name);
                var file = chooser.showOpenDialog(stage);
                if (file != null) {
                    field.setText(file.getAbsolutePath());
                }
            });
            grid.add(choose, 2, row);
        }
        return field;
    }

    private boolean confirm(String title, String content) {
        var confirm = new ButtonType("确认", ButtonBar.ButtonData.OK_DONE);
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, content, confirm, ButtonType.CANCEL);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.initOwner(stage);
        return dialog.showAndWait().orElse(ButtonType.CANCEL).equals(confirm);
    }

    private void alert(String title, String content) {
        var dialog = new Alert(Alert.AlertType.INFORMATION, content, ButtonType.OK);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        if (stage != null && stage.isShowing()) {
            dialog.initOwner(stage);
        }
        dialog.showAndWait();
    }

    @Override
    public void stop() throws IOException {
        if (refreshTimer != null) {
            refreshTimer.stop();
        }
        executor.shutdownNow();
        if (lockChannel != null) {
            lockChannel.close();
        }
    }
}
