package de.cadoculus.occjfx.fx;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Legend of the colors by attribute ({@link OcctShaders#colorByAttribute}): attribute value and
 * color pairs, meant as overlay on top of an {@link OcctView} (put both into a StackPane). It
 * lets the mouse through to the view.
 * <p>
 * Up to {@link #MAX_ENTRIES} distinct values are listed one by one, more as a color bar from
 * min to max.
 */
public final class ColorLegend extends VBox {

    /** More distinct values than this are shown as a color bar. */
    public static final int MAX_ENTRIES = 12;

    private final Label title = new Label();

    public ColorLegend() {
        setSpacing(4);
        setPadding(new Insets(8, 10, 8, 10));
        setStyle("-fx-background-color: rgba(255,255,255,0.85); -fx-background-radius: 6;"
                + " -fx-border-color: rgba(0,0,0,0.25); -fx-border-radius: 6;");
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setMouseTransparent(true);
        title.setStyle("-fx-font-weight: bold;");
        showMessage("Legend", "no colors by attribute");
    }

    /**
     * The palette of the sample shaders ({@code occjfxPalette} in {@code occjfx_attributes.glsl}):
     * blue - cyan - green - yellow - red for t in 0..1.
     */
    public static Color paletteColor(double t) {
        t = Math.max(0, Math.min(1, t));
        return Color.color(clamp(1.5 - Math.abs(4 * t - 3)), clamp(1.5 - Math.abs(4 * t - 2)),
                clamp(1.5 - Math.abs(4 * t - 1)));
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** A title and a text instead of colors (e.g. when nothing is colored by an attribute). */
    public void showMessage(String heading, String text) {
        title.setText(heading);
        Label l = new Label(text);
        l.setStyle("-fx-font-style: italic;");
        getChildren().setAll(title, l);
    }

    /**
     * Shows the colors of an attribute.
     *
     * @param attribute name of the attribute (title)
     * @param min       value mapped to the first palette color
     * @param max       value mapped to the last palette color
     * @param values    the values occurring (duplicates are ignored)
     */
    public void showAttribute(String attribute, double min, double max, Collection<Double> values) {
        title.setText(attribute);
        List<javafx.scene.Node> rows = new ArrayList<>();
        rows.add(title);
        double span = Math.max(1e-6, max - min);
        TreeSet<Double> distinct = new TreeSet<>(values);
        if (!distinct.isEmpty() && distinct.size() <= MAX_ENTRIES) {
            for (double v : distinct) {
                rows.add(row(paletteColor((v - min) / span), format(v)));
            }
        } else {
            Stop[] stops = new Stop[5];
            for (int i = 0; i < stops.length; i++) {
                double offset = i / (stops.length - 1.0);
                stops[i] = new Stop(offset, paletteColor(1 - offset)); // max at the top
            }
            Rectangle bar = new Rectangle(14, 110,
                    new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, stops));
            bar.setStroke(Color.gray(0.3));
            VBox labels = new VBox(new Label(format(max)), spacer(), new Label(format(min)));
            labels.setPrefHeight(110);
            HBox h = new HBox(8, bar, labels);
            h.setAlignment(Pos.CENTER_LEFT);
            rows.add(h);
        }
        getChildren().setAll(rows);
    }

    private static Region spacer() {
        Region r = new Region();
        VBox.setVgrow(r, javafx.scene.layout.Priority.ALWAYS);
        return r;
    }

    private static HBox row(Color color, String text) {
        Rectangle swatch = new Rectangle(14, 14, color);
        swatch.setStroke(Color.gray(0.3));
        HBox h = new HBox(8, swatch, new Label(text));
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static String format(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v)
                : String.format(Locale.US, "%.3g", v);
    }
}
