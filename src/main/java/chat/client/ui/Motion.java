package chat.client.ui;

import javafx.animation.Interpolator;
import javafx.animation.Transition;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.prefs.Preferences;

/** Short, interruptible transitions on the JavaFX application thread. */
final class Motion {
    private static final Interpolator EASE = Interpolator.SPLINE(0.2, 0, 0, 1);
    private static final Preferences PREFS = Preferences.userNodeForPackage(Motion.class);
    private static final String REDUCE_KEY = "reduceMotion";
    private static final BooleanProperty reduced = new SimpleBooleanProperty(PREFS.getBoolean(REDUCE_KEY, false));
    private static final Object BUTTON_HOOK = new Object();
    private static final Map<Node, Tween> active = new IdentityHashMap<>();

    static {
        reduced.addListener((obs, previous, value) -> {
            if (value) {
                List.copyOf(active.values()).forEach(Tween::finish);
            }
        });
    }

    private Motion() {
    }

    static CheckBox reduceToggle() {
        CheckBox toggle = new CheckBox("减少动态效果");
        toggle.getStyleClass().add("reduce-motion");
        toggle.selectedProperty().bindBidirectional(reduced);
        toggle.setOnAction(event -> PREFS.putBoolean(REDUCE_KEY, toggle.isSelected()));
        return toggle;
    }

    static void install(Scene scene) {
        scene.windowProperty().flatMap(Window::showingProperty).orElse(false).subscribe(showing -> {
            if (showing) {
                enter(scene.getRoot(), 0, 4);
            }
        });
        // A second Windows shortcut can open Chat in a separate JVM.
        scene.windowProperty().flatMap(Window::focusedProperty).orElse(false).subscribe(focused -> {
            if (focused) {
                reduced.set(PREFS.getBoolean(REDUCE_KEY, reduced.get()));
            }
        });
        // Hook dynamically created buttons before their skin handles the first press.
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> watchButton(event.getTarget()));
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> watchButton(event.getTarget()));
    }

    private static void watchButton(Object target) {
        for (Node node = target instanceof Node n ? n : null; node != null; node = node.getParent()) {
            if (node instanceof Button button) {
                if (button.getProperties().putIfAbsent(BUTTON_HOOK, true) == null) {
                    button.armedProperty().addListener((obs, previous, armed) -> press(button, armed));
                }
                return;
            }
        }
    }

    private static void press(Button button, boolean armed) {
        double start = button.getScaleX();
        double end = armed ? 1 - Math.min(0.035, 4 / Math.max(1, button.getWidth())) : 1;
        if (reduced.get()) {
            button.setScaleX(1);
            button.setScaleY(1);
            return;
        }
        play(button, 90, t -> {
            double scale = reduced.get() ? 1 : start + (end - start) * t;
            button.setScaleX(scale);
            button.setScaleY(scale);
        }, null);
    }

    static void fade(Node node) {
        reveal(node, 120, 0, 0, 1, null);
    }

    static void conversation(Node messages) {
        // The new conversation must be readable even on the first frame.
        play(messages, 120, t -> messages.setOpacity(1 - 0.15 * (1 - t)), null);
    }

    static void highlight(Node row) {
        finish(row);
        String original = row.getStyle();
        boolean light = Theme.LIGHT.equals(Theme.current());
        String rgb = light ? "66,42,213," : "181,156,255,";
        start(row, reduced.get() ? 500 : 900, t -> {
            double glow = Math.min(t * 7, 1) * (1 - t);
            double alpha = Math.round(glow * (light ? 190 : 280)) / 1000.0;
            row.setStyle(original + "; -fx-background-color: rgba(" + rgb + alpha + "); -fx-background-radius: 8;");
        }, () -> row.setStyle(original), Interpolator.LINEAR);
    }

    static void fadeOut(Node node, Runnable onDone) {
        double opacity = node.getOpacity();
        play(node, 180, t -> node.setOpacity(opacity * (1 - t)), onDone);
    }

    static void enter(Node node, double x, double y) {
        reveal(node, 180, x, y, 1, null);
    }

    static void pop(Node node, double x, double y) {
        reveal(node, 160, x, y, 0.975, null);
    }

    static void message(Node node, Runnable onDone) {
        reveal(node, 160, 0, 6, 1, onDone);
    }

    private static void reveal(Node node, int millis, double x, double y, double scale, Runnable onDone) {
        boolean move = !reduced.get();
        play(node, millis, t -> {
            node.setOpacity(t);
            if (move) {
                if (x != 0) {
                    node.setTranslateX(x * (1 - t));
                }
                if (y != 0) {
                    node.setTranslateY(y * (1 - t));
                }
                if (scale != 1) {
                    node.setScaleX(scale + (1 - scale) * t);
                    node.setScaleY(node.getScaleX());
                }
            }
        }, onDone);
    }

    // Capture just the visible scene before CSS changes. The overlay never takes input or layout space.
    static void crossfadeTheme(Scene scene) {
        if (!(scene.getRoot() instanceof Pane root) || scene.getWindow() == null || !scene.getWindow().isShowing()) {
            return;
        }
        ImageView old = new ImageView(scene.snapshot(null));
        old.setManaged(false);
        old.setMouseTransparent(true);
        root.getChildren().add(old);
        play(root, 200, t -> old.setOpacity(1 - t), () -> root.getChildren().remove(old));
    }

    static void finish(Node target) {
        Tween previous = active.get(target);
        if (previous != null) {
            previous.finish();
        }
    }

    private static void play(Node target, int millis, DoubleConsumer frame, Runnable onDone) {
        finish(target);
        start(target, reduced.get() ? 70 : millis, frame, onDone, EASE);
    }

    private static void start(Node target, int millis, DoubleConsumer frame, Runnable onDone,
                              Interpolator curve) {
        Tween next = new Tween(target, millis, frame, onDone);
        next.setInterpolator(curve);
        active.put(target, next);
        frame.accept(0);
        next.play();
    }

    private static final class Tween extends Transition {
        private final Node target;
        private final DoubleConsumer frame;
        private final Runnable onDone;

        Tween(Node target, int millis, DoubleConsumer frame, Runnable onDone) {
            this.target = target;
            this.frame = frame;
            this.onDone = onDone;
            setCycleDuration(Duration.millis(millis));
            setOnFinished(event -> finish());
        }

        @Override
        protected void interpolate(double t) {
            frame.accept(t);
        }

        void finish() {
            if (active.remove(target, this)) {
                stop();
                frame.accept(1);
                if (onDone != null) {
                    onDone.run();
                }
            }
        }
    }
}
