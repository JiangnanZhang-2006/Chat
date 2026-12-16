package chat.client.update;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ProgressIndicator;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

public final class DesktopUpdates {
    private static final ButtonType LATER = new ButtonType("稍后", ButtonBar.ButtonData.CANCEL_CLOSE);
    private static UpdateInstallation installation;
    private static boolean windows;
    private static boolean installing;
    private static State state = State.IDLE;
    private static Alert manualCheck;

    private enum State { IDLE, CHECKING, UPDATING }

    private DesktopUpdates() {
    }

    public static boolean enter() {
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher == null) {
            return true;
        }
        windows = System.getProperty("os.name").startsWith("Windows");
        try {
            installation = UpdateInstallation.enter(launcher, windows);
            return installation != null;
        } catch (IOException | RuntimeException ex) {
            System.err.println("无法初始化 Chat 更新：" + ex);
            return true;
        }
    }

    public static void leave() {
        if (installation != null) {
            try {
                installation.close();
            } catch (IOException ex) {
                System.err.println("无法清理 Chat 更新状态：" + ex);
            }
        }
    }

    public static boolean installing() {
        return installing;
    }

    public static void check() {
        check(true);
    }

    public static void checkManually(Window owner) {
        if (installation == null || System.getProperty("chat.update.key", "").isBlank()) {
            notice(owner, "当前运行方式不支持应用内更新。");
            return;
        }
        if (state == State.UPDATING) {
            notice(owner, "已有更新正在处理。");
            return;
        }
        if (manualCheck != null && manualCheck.isShowing()) {
            manualCheck.getDialogPane().getScene().getWindow().requestFocus();
            return;
        }
        manualCheck = dialog(owner, "正在检查更新…", ButtonType.CLOSE);
        manualCheck.setGraphic(new ProgressIndicator());
        manualCheck.show();
        check(false);
    }

    private static void check(boolean startup) {
        String publicKey = System.getProperty("chat.update.key", "");
        if (state != State.IDLE || installation == null || publicKey.isBlank()) {
            return;
        }
        state = State.CHECKING;
        Thread.startVirtualThread(() -> {
            try {
                String result = startup ? installation.previousResult() : "";
                if (!result.isEmpty()) {
                    Platform.runLater(() -> {
                        state = State.IDLE;
                        if (manualCheck != null && manualCheck.isShowing()) {
                            check(false);
                        } else if ("failed".equals(result)) {
                            notice("更新未完成，请从 GitHub Releases 下载安装包重试。");
                        }
                    });
                    return;
                }
                UpdateFeed feed = UpdateFeed.configured(UpdateRelease.publicKey(publicKey), windows);
                String version = System.getProperty("chat.update.version", "");
                UpdateRelease release = feed.check(version);
                Platform.runLater(() -> finishCheck(feed, release, "当前已是最新版本（" + version + "）。"));
            } catch (IOException | GeneralSecurityException | IllegalArgumentException ex) {
                System.err.println("检查 Chat 更新失败：" + ex);
                Platform.runLater(() -> finishCheck(null, null, "检查更新失败，请稍后重试。"));
            }
        });
    }

    private static void finishCheck(UpdateFeed feed, UpdateRelease release, String message) {
        Alert progress = manualCheck;
        manualCheck = null;
        boolean showResult = progress != null && progress.isShowing();
        if (release == null || windows().isEmpty()) {
            state = State.IDLE;
            if (showResult) {
                progress.setGraphic(null);
                progress.setContentText(message);
                progress.getDialogPane().getButtonTypes().setAll(ButtonType.OK);
            }
            return;
        }
        Window owner = owner(showResult ? progress.getOwner() : null);
        if (showResult) {
            progress.close();
        }
        state = State.UPDATING;
        offerDownload(owner, feed, release);
    }

    private static void offerDownload(Window owner, UpdateFeed feed, UpdateRelease release) {
        var update = new ButtonType("更新并重启", ButtonBar.ButtonData.OK_DONE);
        Alert dialog = dialog(owner, "Chat " + release.version() + " 已发布", update, LATER);
        dialog.setOnHidden(event -> {
            if (update.equals(dialog.getResult())) {
                download(owner, feed, release);
            } else {
                state = State.IDLE;
            }
        });
        dialog.show();
    }

    private static void download(Window owner, UpdateFeed feed, UpdateRelease release) {
        var progress = dialog(owner, "正在下载并验证更新，其他窗口可以继续使用。", ButtonType.CLOSE);
        progress.setGraphic(new ProgressIndicator());
        progress.getDialogPane().lookupButton(ButtonType.CLOSE).setVisible(false);
        progress.setOnCloseRequest(event -> event.consume());
        progress.show();
        Thread.startVirtualThread(() -> {
            Path file = null;
            try {
                file = installation.staging().resolve(release.assetName(windows));
                feed.download(release, file);
                Path verified = file;
                Platform.runLater(() -> {
                    progress.setOnCloseRequest(null);
                    progress.close();
                    install(owner, release, verified);
                });
            } catch (IOException ex) {
                discard(file);
                Platform.runLater(() -> {
                    progress.setOnCloseRequest(null);
                    progress.close();
                    state = State.IDLE;
                    notice("更新下载或校验失败。可以继续使用当前版本。");
                });
            }
        });
    }

    private static void install(Window owner, UpdateRelease release, Path file) {
        int count = windows().size();
        if (count == 0) {
            state = State.IDLE;
            discard(file);
            return;
        }
        if (count > 1) {
            awaitOtherWindows(owner, release, file);
            return;
        }
        installing = true;
        Platform.setImplicitExit(false);
        Thread.startVirtualThread(() -> {
            try {
                if (installation.start(release, file)) {
                    Platform.runLater(Platform::exit);
                } else {
                    Platform.runLater(() -> {
                        resume();
                        awaitOtherWindows(owner, release, file);
                    });
                }
            } catch (IOException | RuntimeException ex) {
                System.err.println("启动 Chat 安装程序失败：" + ex);
                discard(file);
                Platform.runLater(() -> {
                    state = State.IDLE;
                    resume();
                    notice("无法启动安装，当前版本可以继续使用。");
                });
            }
        });
    }

    private static void awaitOtherWindows(Window previousOwner, UpdateRelease release, Path file) {
        if (windows().isEmpty()) {
            state = State.IDLE;
            discard(file);
            return;
        }
        var continueButton = new ButtonType("继续安装", ButtonBar.ButtonData.OK_DONE);
        Window owner = owner(previousOwner);
        Alert dialog = dialog(owner, "请保留当前窗口，关闭其他 Chat 窗口后继续安装。", continueButton, LATER);
        dialog.setOnHidden(event -> {
            if (continueButton.equals(dialog.getResult())) {
                install(owner, release, file);
            } else {
                state = State.IDLE;
                discard(file);
            }
        });
        dialog.show();
    }

    private static void resume() {
        installing = false;
        Platform.setImplicitExit(true);
        if (windows().isEmpty()) {
            Platform.exit();
        }
    }

    private static void notice(String message) {
        notice(null, message);
    }

    private static void notice(Window preferred, String message) {
        if (!windows().isEmpty()) {
            dialog(owner(preferred), message, ButtonType.OK).show();
        }
    }

    private static Window owner(Window previous) {
        if (previous != null && previous.isShowing()) {
            return previous;
        }
        var candidates = windows();
        return candidates.stream().filter(Window::isFocused).findFirst().orElse(candidates.getLast());
    }

    private static Alert dialog(Window owner, String message, ButtonType... buttons) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, buttons);
        alert.setTitle("Chat 更新");
        alert.setHeaderText(null);
        alert.initOwner(owner);
        alert.initModality(Modality.NONE);
        return alert;
    }

    private static java.util.List<Window> windows() {
        return Window.getWindows().stream()
                .filter(window -> window instanceof Stage stage && stage.getOwner() == null)
                .toList();
    }

    private static void discard(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
                Files.deleteIfExists(file.getParent());
            } catch (IOException ex) {
                System.err.println("无法清理更新下载：" + ex);
            }
        }
    }
}
