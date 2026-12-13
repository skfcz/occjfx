package de.cadoculus.occjfx.fx;

import javafx.scene.paint.Color;

/**
 * How the shader draws selected or hovered faces and edges of attributed objects, see
 * {@link OcctViewer#setShaderHighlight}.
 *
 * @param r            red of the highlight color, 0..1
 * @param g            green, 0..1
 * @param b            blue, 0..1
 * @param amount       how much of the highlight color replaces the own color: 0 keeps the color
 *                     (e.g. only transparency), 1 draws in the highlight color
 * @param transparency 0 opaque .. 1 invisible
 */
public record HighlightStyle(double r, double g, double b, double amount, double transparency) {

    /** No visible change. */
    public static final HighlightStyle NONE = new HighlightStyle(0, 0, 0, 0, 0);

    public HighlightStyle {
        amount = clamp(amount);
        transparency = clamp(transparency);
    }

    public static HighlightStyle of(Color color, double amount, double transparency) {
        return new HighlightStyle(color.getRed(), color.getGreen(), color.getBlue(), amount, transparency);
    }

    public Color color() {
        return Color.color(clamp(r), clamp(g), clamp(b));
    }

    public HighlightStyle withColor(Color color) {
        return of(color, amount, transparency);
    }

    public HighlightStyle withAmount(double newAmount) {
        return new HighlightStyle(r, g, b, newAmount, transparency);
    }

    public HighlightStyle withTransparency(double newTransparency) {
        return new HighlightStyle(r, g, b, amount, newTransparency);
    }

    float[] rgbaMix() {
        return new float[]{(float) r, (float) g, (float) b, (float) amount};
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
