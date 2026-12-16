package chat.client.ui;

import javafx.collections.ObservableList;
import javafx.css.Styleable;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

public final class Theme {
    public static final String BLACK = "black";
    public static final String LIGHT = "light";

    private static final String KEY = "theme";
    private static final String BLACK_CLASS = "theme-black";
    private static final String LIGHT_CLASS = "theme-light";
    private static final Preferences PREFS = Preferences.userNodeForPackage(Theme.class);
    private static final List<Scene> scenes = new ArrayList<>();
    private static final List<Runnable> listeners = new ArrayList<>();
    private static String current = read();

    private Theme() {
    }

    public static String current() {
        return current;
    }

    public static void install(Scene scene) {
        if (scene == null) {
            return;
        }
        paint(scene.getRoot());
        if (!scenes.contains(scene)) {
            scenes.add(scene);
        }
    }

    public static void use(String name) {
        String next = LIGHT.equals(name) ? LIGHT : BLACK;
        if (next.equals(current)) {
            return;
        }
        current = next;
        PREFS.put(KEY, next);
        try {
            PREFS.flush();
        } catch (BackingStoreException ignored) {
        }
        for (Scene scene : List.copyOf(scenes)) {
            paint(scene.getRoot());
        }
        for (Runnable listener : List.copyOf(listeners)) {
            listener.run();
        }
    }

    public static void listen(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public static void paint(Styleable node) {
        if (node == null) {
            return;
        }
        ObservableList<String> classes = node.getStyleClass();
        classes.remove(BLACK_CLASS);
        classes.remove(LIGHT_CLASS);
        classes.add(LIGHT.equals(current) ? LIGHT_CLASS : BLACK_CLASS);
    }

    public static HBox choices() {
        Region black = swatch(BLACK);
        Region light = swatch(LIGHT);
        HBox row = new HBox(10, black, light);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("theme-choices");
        Runnable mark = () -> {
            mark(black, BLACK);
            mark(light, LIGHT);
        };
        mark.run();
        listen(mark);
        black.setOnMouseClicked(event -> {
            event.consume();
            use(BLACK);
        });
        light.setOnMouseClicked(event -> {
            event.consume();
            use(LIGHT);
        });
        return row;
    }

    private static Region swatch(String name) {
        Region region = new Region();
        region.getStyleClass().addAll("theme-swatch", "swatch-" + name);
        region.setMinSize(16, 16);
        region.setPrefSize(16, 16);
        region.setMaxSize(16, 16);
        return region;
    }

    private static void mark(Region region, String name) {
        region.getStyleClass().remove("picked");
        if (name.equals(current)) {
            region.getStyleClass().add("picked");
        }
    }

    private static String read() {
        String value = PREFS.get(KEY, BLACK);
        return LIGHT.equals(value) ? LIGHT : BLACK;
    }
}
