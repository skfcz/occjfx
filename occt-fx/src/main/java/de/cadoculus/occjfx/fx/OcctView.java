package de.cadoculus.occjfx.fx;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Point3D;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import de.cadoculus.occjfx.occt.ais.AIS_InteractiveObject;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A JavaFX node showing an OpenCascade 3D view.
 * <p>
 * The scene is rendered natively by OCCT into an offscreen framebuffer ({@link OcctViewer});
 * the pixels are written directly into the {@link ByteBuffer} behind a JavaFX
 * {@link PixelBuffer}, which backs the {@link WritableImage} displayed by an {@link ImageView}
 * (no intermediate Java copies). Rendering happens on the JavaFX application thread, at most
 * once per pulse and only when something changed. Mouse input is forwarded to OCCT's
 * {@code AIS_ViewController}:
 * <ul>
 *   <li>left drag: rotate, middle drag (or Ctrl+left): pan, right drag / wheel: zoom</li>
 *   <li>left click: select, Shift+click: add to selection</li>
 * </ul>
 * The view renders at device resolution on HiDPI screens.
 * <p>
 * {@link #setOnHover} and {@link #setOnSelect} report the picked objects, faces or edges (as
 * {@link Pick}s with object id, face / edge index and attribute record), see
 * {@link OcctViewer.SelectionMode} for the granularity.
 */
public class OcctView extends Region {

    private final ImageView imageView = new ImageView();
    private final OcctViewer viewer;
    private final ReadOnlyObjectWrapper<String> error = new ReadOnlyObjectWrapper<>(this, "error");
    private final ReadOnlyObjectWrapper<Point3D> hoveredPoint = new ReadOnlyObjectWrapper<>(this, "hoveredPoint");
    private boolean mouseInside;
    private final ObservableList<TopoDS_Shape> selection = FXCollections.observableArrayList();
    private final AnimationTimer timer;

    private PixelBuffer<ByteBuffer> pixelBuffer;
    private MemorySegment pixels;
    private int pixelWidth;
    private int pixelHeight;
    private double scale = 1.0;
    private boolean dirty = true;
    private boolean selectionCheckPending;
    private boolean firstFit = true;
    private boolean autoFit = true;
    private boolean disposed;
    private Consumer<Pick> onHover;
    private Consumer<List<Pick>> onSelect;
    private Pick hovered;
    private List<Pick> picked = List.of();

    /** Creates the view; must be called on the JavaFX application thread. */
    public OcctView() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("OcctView must be created on the JavaFX application thread");
        }
        viewer = new OcctViewer(64, 64);
        imageView.setPreserveRatio(false);
        imageView.setSmooth(false);
        getChildren().add(imageView);
        setMinSize(16, 16);
        setPrefSize(800, 600);
        setFocusTraversable(true);

        addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            requestFocus();
            mouseButtons(e);
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, e -> {
            mouseButtons(e);
            selectionCheckPending = true;
        });
        addEventHandler(MouseEvent.MOUSE_ENTERED, e -> mouseInside = true);
        addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            mouseInside = false;
            hoveredPoint.set(null);
        });
        addEventHandler(MouseEvent.MOUSE_MOVED, this::mouseMove);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::mouseMove);
        addEventHandler(ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() != 0 && !disposed) {
                viewer.mouseScroll(px(e.getX()), px(e.getY()), e.getDeltaY() / 40.0);
                requestRender();
            }
            e.consume();
        });

        // follow the output scale of the window (HiDPI)
        sceneProperty().addListener((o, a, scene) -> {
            if (scene != null) {
                scene.windowProperty().addListener((o2, w0, w) -> watchScale(w));
                watchScale(scene.getWindow());
            }
        });

        timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                renderIfNeeded();
            }
        };
        timer.start();
    }

    private void watchScale(Window w) {
        if (w != null) {
            w.outputScaleXProperty().addListener((o, a, b) -> requestLayout());
            requestLayout();
        }
    }

    // ---- public API ----------------------------------------------------------------------------

    /** The native viewer, e.g. for camera and display settings. Use on the FX thread only. */
    public OcctViewer getViewer() {
        return viewer;
    }

    /** Displays a shape with a color; returns its object id. */
    public int display(TopoDS_Shape shape, Color color) {
        int id = viewer.display(shape, color.getRed(), color.getGreen(), color.getBlue(), 1.0 - color.getOpacity(),
                OcctViewer.DisplayMode.SHADED);
        if (firstFit && autoFit) {
            firstFit = false;
            viewer.fitAll();
        }
        requestRender();
        return id;
    }

    /**
     * Whether the camera is fitted to the first shape displayed after creation or
     * {@link #clear()} (default true). Switch it off if the camera is controlled from outside,
     * e.g. by {@link OcctViewer#setCamera}.
     */
    public void setAutoFit(boolean autoFit) {
        this.autoFit = autoFit;
    }

    /**
     * Displays a text label at a 3D point, always facing the camera, {@code height} pixels high;
     * see {@link OcctViewer#displayText}. Returns its object id.
     */
    public int displayText(Point3D position, String text, Color color, double height,
                           OcctViewer.HAlign hAlign, OcctViewer.VAlign vAlign) {
        int id = viewer.displayText(position.getX(), position.getY(), position.getZ(), text,
                color.getRed(), color.getGreen(), color.getBlue(), height, hAlign, vAlign);
        requestRender();
        return id;
    }

    /**
     * Displays an interactive object created through the binding (text labels, dimensions,
     * trihedrons, styled shapes, ...); see {@link OcctViewer#display(AIS_InteractiveObject, int, boolean)}.
     * Returns its object id.
     */
    public int display(AIS_InteractiveObject object, boolean selectable) {
        int id = viewer.display(object, selectable);
        requestRender();
        return id;
    }

    /** Links an object to the viewer before it is styled and displayed; see {@link OcctViewer#attach}. */
    public void attach(AIS_InteractiveObject object) {
        viewer.attach(object);
    }

    /** Shows the changes made to a displayed object; see {@link OcctViewer#redisplay(int)}. */
    public void redisplay(int id) {
        viewer.redisplay(id);
        requestRender();
    }

    /** The interactive object behind an id; see {@link OcctViewer#object(int)}. */
    public AIS_InteractiveObject object(int id) {
        return viewer.object(id);
    }

    public void remove(int id) {
        viewer.remove(id);
        requestRender();
    }

    public void clear() {
        viewer.clear();
        selection.clear();
        picked = List.of();
        hovered = null;
        firstFit = true;
        requestRender();
    }

    public void fitAll() {
        viewer.fitAll();
        requestRender();
    }

    /**
     * Displays a shape with user attributes (see {@link OcctViewer#displayAttributed}) in the
     * given color; all faces and edges refer to {@code record} until set otherwise.
     */
    public int displayAttributed(TopoDS_Shape shape, Color color, int record) {
        int id = viewer.displayAttributed(shape, color.getRed(), color.getGreen(), color.getBlue(),
                1.0 - color.getOpacity(), OcctViewer.DisplayMode.SHADED, record);
        if (firstFit && autoFit) {
            firstFit = false;
            viewer.fitAll();
        }
        requestRender();
        return id;
    }

    /** Uses the attribute table for the shaders, see {@link OcctViewer#setAttributeTable}. */
    public void setAttributeTable(AttributeTable table) {
        viewer.setAttributeTable(table);
        requestRender();
    }

    /**
     * Shows changed attribute values: uploads the attribute table if it changed since it was set
     * and redraws. Records reassigned with {@link OcctViewer#setSubShapeRecords} are shown with
     * the next frame anyway; nothing is rebuilt.
     */
    public void syncAttributes() {
        viewer.syncAttributes();
        requestRender();
    }

    /** Highlighting by the custom shaders, see {@link OcctViewer#setShaderHighlight}. */
    public void setShaderHighlight(HighlightStyle selected, HighlightStyle hovered) {
        viewer.setShaderHighlight(selected, hovered);
        selectionCheckPending = true; // switching clears the selection
        requestRender();
    }

    /**
     * Called with the entity under the mouse whenever it changes (null when the mouse leaves
     * it), on the JavaFX thread.
     */
    public void setOnHover(Consumer<Pick> onHover) {
        this.onHover = onHover;
    }

    /**
     * Called with the selected entities whenever a click changed the selection (an empty list
     * when the selection was cleared), on the JavaFX thread.
     */
    public void setOnSelect(Consumer<List<Pick>> onSelect) {
        this.onSelect = onSelect;
    }

    /**
     * The 3D point (world coordinates) under the mouse: where the pick ray through the mouse
     * position first hits the entity under the mouse; null if there is none or the mouse is
     * outside the view. Updated after each rendered frame.
     */
    public ReadOnlyObjectProperty<Point3D> hoveredPointProperty() {
        return hoveredPoint.getReadOnlyProperty();
    }

    /** The 3D point under the mouse, or null, see {@link #hoveredPointProperty()}. */
    public Point3D getHoveredPoint() {
        return hoveredPoint.get();
    }

    /** The entity under the mouse, or null. */
    public Pick getHovered() {
        return hovered;
    }

    /** The selected entities (as of the last click). */
    public List<Pick> getPicked() {
        return picked;
    }

    /** Currently selected (sub-)shapes, updated after mouse clicks. */
    public ObservableList<TopoDS_Shape> getSelection() {
        return selection;
    }

    /** Last rendering error (e.g. no OpenGL), or null. */
    public ReadOnlyObjectProperty<String> errorProperty() {
        return error.getReadOnlyProperty();
    }

    /** Schedules a new frame (call after changing the scene through {@link #getViewer()}). */
    public void requestRender() {
        dirty = true;
    }

    /** Renders the current frame into a new image (e.g. for snapshots). */
    public WritableImage snapshotImage() {
        renderNow();
        WritableImage copy = new WritableImage(pixelWidth, pixelHeight);
        copy.getPixelWriter().setPixels(0, 0, pixelWidth, pixelHeight, PixelFormat.getByteBgraPreInstance(),
                pixels.asByteBuffer(), pixelWidth * 4);
        return copy;
    }

    /** Releases the native viewer. */
    public void dispose() {
        if (!disposed) {
            disposed = true;
            timer.stop();
            selection.clear();
            viewer.close();
        }
    }

    // ---- layout & rendering --------------------------------------------------------------------

    @Override
    protected void layoutChildren() {
        double w = Math.max(1, getWidth());
        double h = Math.max(1, getHeight());
        Window win = getScene() != null ? getScene().getWindow() : null;
        scale = win != null ? win.getOutputScaleX() : 1.0;
        int pw = (int) Math.ceil(w * scale);
        int ph = (int) Math.ceil(h * scale);
        if (pw != pixelWidth || ph != pixelHeight) {
            allocate(pw, ph);
        }
        imageView.setFitWidth(w);
        imageView.setFitHeight(h);
        imageView.relocate(0, 0);
    }

    private void allocate(int w, int h) {
        if (disposed) {
            return;
        }
        pixelWidth = w;
        pixelHeight = h;
        viewer.resize(w, h);
        ByteBuffer buffer = ByteBuffer.allocateDirect(w * h * 4);
        pixels = MemorySegment.ofBuffer(buffer);
        pixelBuffer = new PixelBuffer<>(w, h, buffer, PixelFormat.getByteBgraPreInstance());
        imageView.setImage(new WritableImage(pixelBuffer));
        imageView.setViewport(new Rectangle2D(0, 0, w, h));
        dirty = true;
        renderNow();
    }

    private void renderIfNeeded() {
        if (disposed || pixelBuffer == null) {
            return;
        }
        if (dirty || viewer.needsRender()) {
            renderNow();
        }
        if (selectionCheckPending) {
            selectionCheckPending = false;
            updateSelection();
        }
    }

    private void renderNow() {
        if (disposed || pixelBuffer == null) {
            return;
        }
        dirty = false;
        pixelBuffer.updateBuffer(pb -> {
            try {
                if (!viewer.render(pixels, pixelWidth * 4)) {
                    error.set("OpenCascade rendering failed");
                }
            } catch (RuntimeException ex) {
                error.set(ex.getMessage());
            }
            return null; // whole image changed
        });
        updateHover();
    }

    /** Dynamic highlighting is evaluated while rendering: report a changed entity under the mouse. */
    private void updateHover() {
        double[] p = mouseInside ? viewer.detectedPoint() : null;
        Point3D point = p == null ? null : new Point3D(p[0], p[1], p[2]);
        if (!Objects.equals(point, hoveredPoint.get())) {
            hoveredPoint.set(point);
        }
        Pick now = viewer.detected();
        if (!Objects.equals(now, hovered)) {
            hovered = now;
            if (onHover != null) {
                onHover.accept(now);
            }
        }
    }

    private void updateSelection() {
        int n = viewer.selectionCount();
        List<TopoDS_Shape> shapes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            TopoDS_Shape s = viewer.selectedShape(i);
            if (s != null) {
                shapes.add(s);
            }
        }
        if (shapes.size() != selection.size() || !sameShapes(shapes, selection)) {
            selection.setAll(shapes);
        }
        List<Pick> picks = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Pick p = viewer.selected(i);
            if (p != null) {
                picks.add(p);
            }
        }
        if (!picks.equals(picked)) {
            picked = List.copyOf(picks);
            if (onSelect != null) {
                onSelect.accept(picked);
            }
        }
    }

    private static boolean sameShapes(List<TopoDS_Shape> a, List<TopoDS_Shape> b) {
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).isSame(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    // ---- input ---------------------------------------------------------------------------------

    private int px(double logical) {
        return (int) Math.round(logical * scale);
    }

    private static int buttons(MouseEvent e) {
        int b = 0;
        if (e.isPrimaryButtonDown()) {
            b |= OcctViewer.MOUSE_LEFT;
        }
        if (e.isMiddleButtonDown()) {
            b |= OcctViewer.MOUSE_MIDDLE;
        }
        if (e.isSecondaryButtonDown()) {
            b |= OcctViewer.MOUSE_RIGHT;
        }
        return b;
    }

    private static int modifiers(MouseEvent e) {
        int m = 0;
        if (e.isShiftDown()) {
            m |= OcctViewer.MOD_SHIFT;
        }
        if (e.isControlDown()) {
            m |= OcctViewer.MOD_CTRL;
        }
        if (e.isAltDown()) {
            m |= OcctViewer.MOD_ALT;
        }
        if (e.isMetaDown()) {
            m |= OcctViewer.MOD_META;
        }
        return m;
    }

    private void mouseButtons(MouseEvent e) {
        if (disposed) {
            return; // events may still arrive while the window closes
        }
        viewer.mouseButtons(px(e.getX()), px(e.getY()), buttons(e), modifiers(e));
        requestRender();
        e.consume();
    }

    private void mouseMove(MouseEvent e) {
        if (disposed) {
            return; // events may still arrive while the window closes
        }
        mouseInside = true;
        viewer.mouseMove(px(e.getX()), px(e.getY()), buttons(e), modifiers(e));
        requestRender();
        e.consume();
    }
}
