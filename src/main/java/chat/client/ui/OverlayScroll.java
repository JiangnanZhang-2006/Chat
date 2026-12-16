package chat.client.ui;

import java.lang.reflect.Field;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.skin.ScrollPaneSkin;
import javafx.util.Duration;

public final class OverlayScroll {
    private static final String KEY = "chat.overlay";
    private static final Duration IDLE = Duration.millis(800);
    private static final Duration FADE = Duration.millis(180);

    private OverlayScroll() {
    }

    public static void install(ScrollPane pane) {
        if (Boolean.TRUE.equals(pane.getProperties().get(KEY))) {
            return;
        }
        pane.getProperties().put(KEY, Boolean.TRUE);
        if (!pane.getStyleClass().contains("overlay-scroll")) {
            pane.getStyleClass().add("overlay-scroll");
        }
        OverlayScrollSkin skin;
        if (pane.getSkin() instanceof OverlayScrollSkin existing) {
            skin = existing;
        } else if (pane.getSkin() != null && !releasePrevious(pane)) {
            return;
        } else {
            skin = new OverlayScrollSkin(pane);
            pane.setSkin(skin);
        }
        watch(pane, skin.verticalBar(), skin.horizontalBar());
    }

    public static void installText(TextArea area) {
        if (area.getStyleClass().contains("bubble-text")) {
            return;
        }
        Runnable hook = () -> {
            Node found = area.lookup(".scroll-pane");
            if (found instanceof ScrollPane pane) {
                install(pane);
            }
        };
        area.skinProperty().addListener((obs, previous, next) -> javafx.application.Platform.runLater(hook));
        if (area.getSkin() != null) {
            javafx.application.Platform.runLater(hook);
        }
    }

    private static boolean releasePrevious(ScrollPane pane) {
        if (!(pane.getSkin() instanceof ScrollPaneSkin skin) || pane.getContent() == null) {
            return false;
        }
        return removeLayoutListener(skin, pane.getContent(), "weakBoundsChangeListener")
                && removeLayoutListener(skin, pane.getContent(), "weakNodeListener");
    }

    private static boolean removeLayoutListener(ScrollPaneSkin skin, Node content, String fieldName) {
        try {
            Field field = ScrollPaneSkin.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            Object listener = field.get(skin);
            if (listener instanceof ChangeListener<?> change) {
                @SuppressWarnings("unchecked")
                ChangeListener<javafx.geometry.Bounds> bounds = (ChangeListener<javafx.geometry.Bounds>) change;
                content.layoutBoundsProperty().removeListener(bounds);
            } else if (listener instanceof InvalidationListener invalidation) {
                content.layoutBoundsProperty().removeListener(invalidation);
            }
            return true;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private static void watch(ScrollPane pane, ScrollBar vertical, ScrollBar horizontal) {
        PauseTransition idle = new PauseTransition(IDLE);
        int[] generation = {0};
        boolean[] dragging = {false};
        Runnable reveal = () -> {
            generation[0]++;
            show(vertical);
            show(horizontal);
            if (dragging[0]) {
                idle.stop();
                return;
            }
            idle.playFromStart();
        };
        idle.setOnFinished(event -> {
            int token = ++generation[0];
            fade(vertical, generation, token);
            fade(horizontal, generation, token);
        });
        pane.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, event -> reveal.run());
        pane.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_MOVED, event -> reveal.run());
        pane.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> {
            if (!onBar(event.getTarget(), vertical, horizontal)) {
                return;
            }
            dragging[0] = true;
            reveal.run();
        });
        pane.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED, event -> {
            if (!dragging[0]) {
                return;
            }
            dragging[0] = false;
            reveal.run();
        });
    }

    private static boolean onBar(Object target, ScrollBar vertical, ScrollBar horizontal) {
        if (!(target instanceof Node node)) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == vertical || current == horizontal) {
                return true;
            }
        }
        return false;
    }

    private static void show(ScrollBar bar) {
        if (!bar.isVisible()) {
            return;
        }
        bar.setOpacity(1);
        bar.setMouseTransparent(false);
    }

    private static void fade(ScrollBar bar, int[] generation, int token) {
        if (!bar.isVisible()) {
            return;
        }
        FadeTransition fade = new FadeTransition(FADE, bar);
        fade.setFromValue(bar.getOpacity());
        fade.setToValue(0);
        fade.setOnFinished(event -> {
            if (generation[0] != token) {
                return;
            }
            bar.setMouseTransparent(true);
        });
        fade.play();
    }
}
