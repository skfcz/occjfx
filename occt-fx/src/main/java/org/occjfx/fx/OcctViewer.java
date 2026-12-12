package org.occjfx.fx;

import org.occjfx.occt.topods.TopoDS_Shape;
import org.occjfx.runtime.Native;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.*;

/**
 * Java side of the native offscreen viewer ({@code occjfx_viewer.h}): an OpenCascade
 * V3d/AIS viewer that renders into an offscreen framebuffer and copies the pixels into a
 * caller supplied memory segment (BGRA, premultiplied, top row first).
 * <p>
 * Toolkit independent: {@link OcctView} uses it for JavaFX, but the pixels can be put into any
 * image. All methods must be called on the thread that created the viewer (it owns an OpenGL
 * context).
 */
public final class OcctViewer implements AutoCloseable {

    /** Mouse button bits. */
    public static final int MOUSE_LEFT = 1, MOUSE_MIDDLE = 2, MOUSE_RIGHT = 4;
    /** Modifier key bits. */
    public static final int MOD_SHIFT = 1, MOD_CTRL = 2, MOD_ALT = 4, MOD_META = 8;

    /** Display modes. */
    public enum DisplayMode { WIREFRAME, SHADED }

    /** Standard view directions. */
    public enum ViewOrientation { ISO, FRONT, BACK, TOP, BOTTOM, LEFT, RIGHT }

    /** Selection granularity, values are TopAbs_ShapeEnum codes. */
    public enum SelectionMode {
        OBJECT(-1), SOLID(2), SHELL(3), FACE(4), WIRE(5), EDGE(6), VERTEX(7);

        final int code;

        SelectionMode(int code) {
            this.code = code;
        }
    }

    private static final class Fn {
        static final MethodHandle create = h("occjfx_viewer_create", FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle destroy = h("occjfx_viewer_destroy", FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle resize = h("occjfx_viewer_resize", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle display = h("occjfx_viewer_display", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS,
                JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_INT));
        static final MethodHandle remove = h("occjfx_viewer_remove", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT));
        static final MethodHandle setColor = h("occjfx_viewer_set_color", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS,
                JAVA_INT, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE));
        static final MethodHandle setTransparency = h("occjfx_viewer_set_transparency",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_DOUBLE));
        static final MethodHandle setObjectDisplayMode = h("occjfx_viewer_set_object_display_mode",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle clear = h("occjfx_viewer_clear", FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle setDisplayMode = h("occjfx_viewer_set_display_mode", FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle setEdgesVisible = h("occjfx_viewer_set_edges_visible", FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN));
        static final MethodHandle fitAll = h("occjfx_viewer_fit_all", FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle setView = h("occjfx_viewer_set_view", FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle setPerspective = h("occjfx_viewer_set_perspective", FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN));
        static final MethodHandle setBackground = h("occjfx_viewer_set_background", FunctionDescriptor.ofVoid(ADDRESS,
                JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE));
        static final MethodHandle setAxesVisible = h("occjfx_viewer_set_axes_visible", FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN));
        static final MethodHandle setCamera = h("occjfx_viewer_set_camera", FunctionDescriptor.ofVoid(ADDRESS,
                JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE,
                JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_BOOLEAN));
        static final MethodHandle getCamera = h("occjfx_viewer_get_camera", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        static final MethodHandle boundingBox = h("occjfx_viewer_bounding_box", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));
        static final MethodHandle setNavigationEnabled = h("occjfx_viewer_set_navigation_enabled",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN));
        static final MethodHandle setAntialiasing = h("occjfx_viewer_set_antialiasing", FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle mouseMove = h("occjfx_viewer_mouse_move", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS,
                JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        static final MethodHandle mouseButtons = h("occjfx_viewer_mouse_buttons", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS,
                JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        static final MethodHandle mouseScroll = h("occjfx_viewer_mouse_scroll", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS,
                JAVA_INT, JAVA_INT, JAVA_DOUBLE));
        static final MethodHandle setSelectionMode = h("occjfx_viewer_set_selection_mode", FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle selectionCount = h("occjfx_viewer_selection_count", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle selectedShape = h("occjfx_viewer_selected_shape", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
        static final MethodHandle selectedId = h("occjfx_viewer_selected_id", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        static final MethodHandle clearSelection = h("occjfx_viewer_clear_selection", FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle render = h("occjfx_viewer_render", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, JAVA_INT));
        static final MethodHandle needsRender = h("occjfx_viewer_needs_render", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));
        static final MethodHandle glInfo = h("occjfx_viewer_gl_info", FunctionDescriptor.of(ADDRESS, ADDRESS));

        private static MethodHandle h(String name, FunctionDescriptor fd) {
            return Native.fn(name, fd);
        }
    }

    private final Thread owner = Thread.currentThread();
    private MemorySegment self;
    private int width;
    private int height;

    /** Creates a viewer with a framebuffer of the given pixel size (needs an X11 display on Linux). */
    public OcctViewer(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        try {
            self = (MemorySegment) Fn.create.invokeExact(this.width, this.height);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
        if (Native.isNull(self)) {
            throw new IllegalStateException("cannot create the OpenCascade viewer");
        }
    }

    private MemorySegment self() {
        if (self == null) {
            throw new IllegalStateException("viewer has been closed");
        }
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("OcctViewer used from " + Thread.currentThread().getName()
                    + ", but it belongs to " + owner.getName());
        }
        return self;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Resizes the framebuffer (pixels). */
    public void resize(int width, int height) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        try {
            boolean ok = (boolean) Fn.resize.invokeExact(self(), width, height);
            Native.check();
            this.width = width;
            this.height = height;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    // ---- scene ---------------------------------------------------------------------------------

    /**
     * Displays a shape; color components 0..1, transparency 0 (opaque) .. 1.
     *
     * @return the object id used by the other scene methods
     */
    public int display(TopoDS_Shape shape, double r, double g, double b, double transparency, DisplayMode mode) {
        try {
            int id = (int) Fn.display.invokeExact(self(), Native.ref(shape, "shape"), r, g, b, transparency,
                    mode.ordinal());
            Native.check();
            return id;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    public boolean remove(int id) {
        try {
            boolean ok = (boolean) Fn.remove.invokeExact(self(), id);
            Native.check();
            return ok;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    public void setColor(int id, double r, double g, double b) {
        call(() -> {
            boolean ok = (boolean) Fn.setColor.invokeExact(self(), id, r, g, b);
        });
    }

    public void setTransparency(int id, double transparency) {
        call(() -> {
            boolean ok = (boolean) Fn.setTransparency.invokeExact(self(), id, transparency);
        });
    }

    public void setDisplayMode(int id, DisplayMode mode) {
        call(() -> {
            boolean ok = (boolean) Fn.setObjectDisplayMode.invokeExact(self(), id, mode.ordinal());
        });
    }

    public void clear() {
        call(() -> { Fn.clear.invokeExact(self()); });
    }

    /** Display mode of all objects. */
    public void setDisplayMode(DisplayMode mode) {
        call(() -> { Fn.setDisplayMode.invokeExact(self(), mode.ordinal()); });
    }

    public void setEdgesVisible(boolean visible) {
        call(() -> { Fn.setEdgesVisible.invokeExact(self(), visible); });
    }

    // ---- camera --------------------------------------------------------------------------------

    public void fitAll() {
        call(() -> { Fn.fitAll.invokeExact(self()); });
    }

    public void setView(ViewOrientation orientation) {
        call(() -> { Fn.setView.invokeExact(self(), orientation.ordinal()); });
    }

    public void setPerspective(boolean perspective) {
        call(() -> { Fn.setPerspective.invokeExact(self(), perspective); });
    }

    /** Vertical gradient background, color components 0..1. */
    public void setBackground(double tr, double tg, double tb, double br, double bg, double bb) {
        call(() -> { Fn.setBackground.invokeExact(self(), tr, tg, tb, br, bg, bb); });
    }

    public void setAxesVisible(boolean visible) {
        call(() -> { Fn.setAxesVisible.invokeExact(self(), visible); });
    }

    /**
     * Camera state: eye and center position, up direction, vertical field of view (degrees,
     * used in perspective projection) and view height (model units, used in orthographic
     * projection).
     */
    public record Camera(double eyeX, double eyeY, double eyeZ,
                         double centerX, double centerY, double centerZ,
                         double upX, double upY, double upZ,
                         double fovy, double orthoHeight, boolean perspective) {
    }

    /**
     * Sets the camera explicitly, e.g. to follow the camera of another 3D scene drawn on top of
     * the OCCT image (the up direction is orthogonalized against the view direction).
     *
     * @param fovyOrHeight perspective: vertical field of view in degrees; orthographic: the view
     *                     height in model units
     */
    public void setCamera(double eyeX, double eyeY, double eyeZ, double centerX, double centerY, double centerZ,
                          double upX, double upY, double upZ, double fovyOrHeight, boolean perspective) {
        call(() -> { Fn.setCamera.invokeExact(self(), eyeX, eyeY, eyeZ, centerX, centerY, centerZ, upX, upY, upZ,
                fovyOrHeight, perspective); });
    }

    /** The current camera. */
    public Camera getCamera() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, 12);
            call(() -> { Fn.getCamera.invokeExact(self(), out); });
            double[] v = out.toArray(JAVA_DOUBLE);
            return new Camera(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10], v[11] != 0);
        }
    }

    /**
     * Bounding box of all displayed objects as {@code {xmin, ymin, zmin, xmax, ymax, zmax}},
     * or null if nothing is displayed.
     */
    public double[] boundingBox() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, 6);
            boolean ok = (boolean) Fn.boundingBox.invokeExact(self(), out);
            Native.check();
            return ok ? out.toArray(JAVA_DOUBLE) : null;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** MSAA samples, 0 to disable antialiasing. */
    public void setAntialiasing(int samples) {
        call(() -> { Fn.setAntialiasing.invokeExact(self(), samples); });
    }

    // ---- input ---------------------------------------------------------------------------------

    public void mouseMove(int x, int y, int buttons, int modifiers) {
        call(() -> {
            boolean r = (boolean) Fn.mouseMove.invokeExact(self(), x, y, buttons, modifiers);
        });
    }

    public void mouseButtons(int x, int y, int buttons, int modifiers) {
        call(() -> {
            boolean r = (boolean) Fn.mouseButtons.invokeExact(self(), x, y, buttons, modifiers);
        });
    }

    public void mouseScroll(int x, int y, double delta) {
        call(() -> {
            boolean r = (boolean) Fn.mouseScroll.invokeExact(self(), x, y, delta);
        });
    }

    /**
     * Enables (default) or disables rotate / pan / zoom by the mouse. Without navigation,
     * forwarded mouse events still highlight (hover) and select (click): use it when the camera
     * is controlled from outside ({@link #setCamera}).
     */
    public void setNavigationEnabled(boolean enabled) {
        call(() -> { Fn.setNavigationEnabled.invokeExact(self(), enabled); });
    }

    // ---- selection -----------------------------------------------------------------------------

    public void setSelectionMode(SelectionMode mode) {
        call(() -> { Fn.setSelectionMode.invokeExact(self(), mode.code); });
    }

    public int selectionCount() {
        try {
            int n = (int) Fn.selectionCount.invokeExact(self());
            Native.check();
            return n;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** Copy of the i-th selected (sub-)shape. */
    public TopoDS_Shape selectedShape(int index) {
        try {
            MemorySegment p = (MemorySegment) Fn.selectedShape.invokeExact(self(), index);
            Native.check();
            return TopoDS_Shape.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** Object id of the i-th selected entity. */
    public int selectedId(int index) {
        try {
            int id = (int) Fn.selectedId.invokeExact(self(), index);
            Native.check();
            return id;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    public void clearSelection() {
        call(() -> { Fn.clearSelection.invokeExact(self()); });
    }

    // ---- rendering -----------------------------------------------------------------------------

    /**
     * Renders a frame into {@code target} (at least {@code height * stride} bytes, BGRA).
     *
     * @return false if rendering failed
     */
    public boolean render(MemorySegment target, int stride) {
        if (target.byteSize() < (long) stride * height || stride < width * 4) {
            throw new IllegalArgumentException("target too small for " + width + "x" + height);
        }
        try {
            boolean ok = (boolean) Fn.render.invokeExact(self(), target, stride);
            Native.check();
            return ok;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** True if the scene changed or an animation runs. */
    public boolean needsRender() {
        try {
            return (boolean) Fn.needsRender.invokeExact(self());
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** OpenGL driver information (available after the first frame). */
    public String glInfo() {
        try {
            return Native.string((MemorySegment) Fn.glInfo.invokeExact(self()));
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    @Override
    public void close() {
        if (self != null) {
            MemorySegment p = self();
            self = null;
            call(() -> { Fn.destroy.invokeExact(p); });
        }
    }

    @FunctionalInterface
    private interface NativeCall {
        void run() throws Throwable;
    }

    private static void call(NativeCall c) {
        try {
            c.run();
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }
}
