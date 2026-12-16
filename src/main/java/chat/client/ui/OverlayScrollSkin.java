package chat.client.ui;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.skin.ScrollPaneSkin;

final class OverlayScrollSkin extends ScrollPaneSkin {
    static final double THICKNESS = 6;

    private final ScrollBar verticalBar = bar(Orientation.VERTICAL);
    private final ScrollBar horizontalBar = bar(Orientation.HORIZONTAL);
    private boolean syncing;

    OverlayScrollSkin(ScrollPane pane) {
        super(pane);
        pane.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        getVerticalScrollBar().setOpacity(0);
        getVerticalScrollBar().setMouseTransparent(true);
        getHorizontalScrollBar().setOpacity(0);
        getHorizontalScrollBar().setMouseTransparent(true);
        verticalBar.setMin(0);
        verticalBar.setMax(1);
        horizontalBar.setMin(0);
        horizontalBar.setMax(1);
        getChildren().addAll(verticalBar, horizontalBar);
        verticalBar.valueProperty().addListener((obs, previous, value) -> scrollTo(pane, true, value.doubleValue()));
        horizontalBar.valueProperty().addListener((obs, previous, value) -> scrollTo(pane, false, value.doubleValue()));
        pane.vvalueProperty().addListener((obs, previous, value) -> follow(verticalBar, value.doubleValue()));
        pane.hvalueProperty().addListener((obs, previous, value) -> follow(horizontalBar, value.doubleValue()));
    }

    ScrollBar verticalBar() {
        return verticalBar;
    }

    ScrollBar horizontalBar() {
        return horizontalBar;
    }

    @Override
    protected void layoutChildren(double x, double y, double w, double h) {
        super.layoutChildren(x, y, w, h);
        boolean needVertical = place(verticalBar, true, x, y, w, h, false);
        place(horizontalBar, false, x, y, w, h, needVertical);
        if (needVertical) {
            place(verticalBar, true, x, y, w, h, horizontalBar.isVisible());
        }
        verticalBar.toFront();
        horizontalBar.toFront();
    }

    private void scrollTo(ScrollPane pane, boolean vertical, double value) {
        if (syncing) {
            return;
        }
        double next = Math.min(1, Math.max(0, value));
        syncing = true;
        if (vertical) {
            pane.setVvalue(next);
        } else {
            pane.setHvalue(next);
        }
        syncing = false;
    }

    private void follow(ScrollBar bar, double value) {
        if (syncing) {
            return;
        }
        syncing = true;
        bar.setValue(Math.min(1, Math.max(0, value)));
        syncing = false;
    }

    private boolean place(ScrollBar bar, boolean vertical, double x, double y, double w, double h, boolean other) {
        ScrollPane pane = getSkinnable();
        double content = contentSize(pane, vertical);
        double view = viewSize(pane, vertical);
        boolean needed = content > view + 1;
        bar.setVisible(needed);
        if (!needed) {
            bar.resizeRelocate(0, 0, 0, 0);
            return false;
        }
        double fraction = content <= 0 ? 1 : Math.min(1, view / content);
        syncing = true;
        bar.setMin(0);
        bar.setMax(1);
        bar.setVisibleAmount(fraction);
        bar.setValue(Math.min(1, Math.max(0, paneValue(pane, vertical))));
        syncing = false;
        if (vertical) {
            double height = other ? h - THICKNESS : h;
            bar.resizeRelocate(x + w - THICKNESS, y, THICKNESS, Math.max(0, height));
        } else {
            double width = other ? w - THICKNESS : w;
            bar.resizeRelocate(x, y + h - THICKNESS, Math.max(0, width), THICKNESS);
        }
        return true;
    }

    private static double paneValue(ScrollPane pane, boolean vertical) {
        return vertical ? pane.getVvalue() : pane.getHvalue();
    }

    private static double viewSize(ScrollPane pane, boolean vertical) {
        if (vertical) {
            return pane.getViewportBounds().getHeight();
        }
        return pane.getViewportBounds().getWidth();
    }

    private static double contentSize(ScrollPane pane, boolean vertical) {
        Node content = pane.getContent();
        if (content == null) {
            return 0;
        }
        if (vertical) {
            return content.getLayoutBounds().getHeight();
        }
        return content.getLayoutBounds().getWidth();
    }

    private static ScrollBar bar(Orientation orientation) {
        ScrollBar bar = new ScrollBar();
        bar.setOrientation(orientation);
        bar.setFocusTraversable(false);
        bar.setVisible(false);
        bar.setOpacity(0);
        bar.setMouseTransparent(true);
        bar.setMinWidth(THICKNESS);
        bar.setPrefWidth(THICKNESS);
        bar.setMaxWidth(THICKNESS);
        bar.setMinHeight(THICKNESS);
        bar.setPrefHeight(THICKNESS);
        bar.setMaxHeight(Double.MAX_VALUE);
        if (orientation == Orientation.HORIZONTAL) {
            bar.setMaxWidth(Double.MAX_VALUE);
            bar.setMaxHeight(THICKNESS);
        }
        return bar;
    }
}
