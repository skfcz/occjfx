package de.cadoculus.occjfx.fx;

import de.cadoculus.occjfx.occt.ais.AIS_InteractiveObject;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.runtime.Native;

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

    /** Horizontal placement of a text label relative to its point: text starts / is centred / ends there. */
    public enum HAlign { LEFT, CENTER, RIGHT }

    /** Vertical placement of a text label relative to its point: text bottom / middle / top there. */
    public enum VAlign { BOTTOM, CENTER, TOP }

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
        static final MethodHandle displayText = h("occjfx_viewer_display_text", FunctionDescriptor.of(JAVA_INT,
                ADDRESS, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, ADDRESS, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE,
                JAVA_DOUBLE, JAVA_INT, JAVA_INT));
        static final MethodHandle displayObject = h("occjfx_viewer_display_object", FunctionDescriptor.of(JAVA_INT,
                ADDRESS, ADDRESS, JAVA_INT, JAVA_BOOLEAN));
        static final MethodHandle attach = h("occjfx_viewer_attach", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        static final MethodHandle redisplay = h("occjfx_viewer_redisplay", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT));
        static final MethodHandle object = h("occjfx_viewer_object", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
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
        static final MethodHandle displayAttributed = h("occjfx_viewer_display_attributed", FunctionDescriptor.of(JAVA_INT,
                ADDRESS, ADDRESS, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_INT, JAVA_INT));
        static final MethodHandle subShapeCount = h("occjfx_viewer_sub_shape_count",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle subShape = h("occjfx_viewer_sub_shape",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT));
        static final MethodHandle setSubShapeRecords = h("occjfx_viewer_set_sub_shape_records",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
        static final MethodHandle setRecord = h("occjfx_viewer_set_record",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle setAttributeTable = h("occjfx_viewer_set_attribute_table",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle setShaders = h("occjfx_viewer_set_shaders",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle setShaderHighlight = h("occjfx_viewer_set_shader_highlight",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_BOOLEAN, ADDRESS, JAVA_FLOAT, ADDRESS, JAVA_FLOAT));
        static final MethodHandle setShaderUniform = h("occjfx_viewer_set_shader_uniform",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        static final MethodHandle checkShaders = h("occjfx_viewer_check_shaders",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));
        static final MethodHandle shaderLog = h("occjfx_viewer_shader_log", FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle setShaderBlending = h("occjfx_viewer_set_shader_blending",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN));
        static final MethodHandle setShadowLight = h("occjfx_viewer_set_shadow_light",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE));
        static final MethodHandle detectedInfo = h("occjfx_viewer_detected_info",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));
        static final MethodHandle detectedPoint = h("occjfx_viewer_detected_point",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));
        static final MethodHandle selectedInfo = h("occjfx_viewer_selected_info",
                FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, ADDRESS));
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

    /**
     * Displays a text label at a 3D point. The text always faces the camera (billboard) and keeps
     * its height in pixels when zooming; it is never picked or highlighted. Remove it with
     * {@link #remove(int)}.
     *
     * @param height text height in pixels
     * @return the object id
     */
    public int displayText(double x, double y, double z, String text, double r, double g, double b, double height,
                           HAlign hAlign, VAlign vAlign) {
        try (Arena arena = Arena.ofConfined()) {
            int id = (int) Fn.displayText.invokeExact(self(), x, y, z, Native.cstring(arena, text), r, g, b, height,
                    hAlign.ordinal(), vAlign.ordinal());
            Native.check();
            return id;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    // ---- interactive objects of the binding (hybrid API) ---------------------------------------

    /**
     * Displays an interactive object created through the binding, e.g. an {@code AIS_TextLabel},
     * {@code PrsDim_LengthDimension}, {@code AIS_Trihedron} or a styled {@code AIS_Shape}. The
     * viewer keeps its own reference, so the Java object may be dropped. To change the object
     * later, change it on the viewer thread and call {@link #redisplay(int)}.
     *
     * @param displayMode the object's display mode, or -1 for its default (for {@code AIS_Shape}:
     *                    0 wireframe, 1 shaded)
     * @param selectable  whether the object is highlighted and picked (as a whole); picks report
     *                    its id
     * @return the object id, used by {@link #remove}, {@link #redisplay} and {@link #object}
     */
    public int display(AIS_InteractiveObject object, int displayMode, boolean selectable) {
        try {
            int id = (int) Fn.displayObject.invokeExact(self(), Native.ref(object, "object"), displayMode, selectable);
            Native.check();
            return id;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** {@link #display(AIS_InteractiveObject, int, boolean)} with the default display mode. */
    public int display(AIS_InteractiveObject object, boolean selectable) {
        return display(object, -1, selectable);
    }

    /**
     * Links an object's attributes to the viewer's defaults without displaying it ({@code display}
     * does this too). Call it before setters that read the default aspects of an object that was
     * not displayed yet: OCCT crashes the process otherwise, e.g. in {@code AIS_Plane.setSize}
     * or {@code AIS_Trihedron.setSize}.
     */
    public void attach(AIS_InteractiveObject object) {
        call(() -> { Fn.attach.invokeExact(self(), Native.ref(object, "object")); });
    }

    /** Recomputes the presentation of a displayed object after its properties were changed. */
    public boolean redisplay(int id) {
        try {
            boolean ok = (boolean) Fn.redisplay.invokeExact(self(), id);
            Native.check();
            return ok;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * The interactive object behind an id, including shapes shown with
     * {@link #display(TopoDS_Shape, double, double, double, double, DisplayMode)} (an
     * {@code AIS_Shape}); null if the id is unknown. Use the {@code downcast} methods of the
     * generated classes for the concrete type, e.g. {@code AIS_Shape.downcast(viewer.object(id))}.
     */
    public AIS_InteractiveObject object(int id) {
        try {
            MemorySegment p = (MemorySegment) Fn.object.invokeExact(self(), id);
            Native.check();
            return Native.isNull(p) ? null : AIS_InteractiveObject.fromOwned(p);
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

    private AttributeTable attributeTable;
    private long uploadedRevision = -1;

    // ---- user attributes and custom shaders -------------------------------------------------

    /**
     * Displays a shape whose faces and edges carry user attributes for custom shaders: all of
     * them refer to {@code record} of the attribute table until {@link #setSubShapeRecords}
     * gives faces / edges their own records. Without custom shaders ({@link #setShaders}) it
     * looks like {@link #display}.
     *
     * @return the object id
     */
    public int displayAttributed(TopoDS_Shape shape, double r, double g, double b, double transparency,
                                 DisplayMode mode, int record) {
        try {
            int id = (int) Fn.displayAttributed.invokeExact(self(), Native.ref(shape, "shape"), r, g, b, transparency,
                    mode.ordinal(), record);
            Native.check();
            return id;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** Number of faces or edges of an attributed object (the range of the sub-shape indices). */
    public int subShapeCount(int id, Pick.SubShapeType type) {
        try {
            int n = (int) Fn.subShapeCount.invokeExact(self(), id, type.code);
            Native.check();
            return n;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** The index-th face / edge of an attributed object (0-based), e.g. to compute its records. */
    public TopoDS_Shape subShape(int id, Pick.SubShapeType type, int index) {
        try {
            MemorySegment p = (MemorySegment) Fn.subShape.invokeExact(self(), id, type.code, index);
            Native.check();
            return TopoDS_Shape.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Sets the record of every face or edge of an attributed object: {@code records[i]} for
     * sub-shape i ({@link #subShape}), -1 = the object's record. Only the entity table on the
     * GPU changes (with the next frame), the geometry is not rebuilt.
     */
    public void setSubShapeRecords(int id, Pick.SubShapeType type, int[] records) {
        if (type == Pick.SubShapeType.NONE) {
            throw new IllegalArgumentException("records are given per FACE or EDGE");
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment seg = arena.allocateFrom(JAVA_INT, records);
            boolean ok = (boolean) Fn.setSubShapeRecords.invokeExact(self(), id, type.code, seg, records.length);
            Native.check();
            if (!ok) {
                throw new IllegalArgumentException("object " + id + " has no attributes");
            }
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** Sets the record of a whole attributed object (used by faces / edges without own record). */
    public void setRecord(int id, int record) {
        call(() -> {
            boolean ok = (boolean) Fn.setRecord.invokeExact(self(), id, record);
        });
    }

    /**
     * Uses this attribute table for the shaders and uploads it to the GPU (with the next frame).
     * After changing values, call {@link #syncAttributes()} (or this method again).
     */
    public void setAttributeTable(AttributeTable table) {
        attributeTable = table;
        uploadedRevision = table.revision();
        float[] data = table.toArray();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment seg = arena.allocateFrom(JAVA_FLOAT, data);
            boolean ok = (boolean) Fn.setAttributeTable.invokeExact(self(), seg, Math.max(1, table.size()),
                    table.stride() / 4);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Brings the GPU copy of the attribute table up to date after values were changed or records
     * added ({@link AttributeTable#revision()} changed); cheap if nothing changed. Records of
     * faces / edges ({@link #setSubShapeRecords}, {@link #setRecord}) are synchronized on their
     * own. Neither rebuilds the geometry.
     *
     * @return true if the table was uploaded
     */
    public boolean syncAttributes() {
        if (attributeTable == null || attributeTable.revision() == uploadedRevision) {
            return false;
        }
        setAttributeTable(attributeTable);
        return true;
    }

    /** The table set by {@link #setAttributeTable}, or null. */
    public AttributeTable getAttributeTable() {
        return attributeTable;
    }

    /**
     * Lets the custom shaders draw the highlighting of attributed objects instead of
     * OpenCascade's highlight presentations: selected and hovered faces / edges (or whole objects,
     * in selection mode {@link SelectionMode#OBJECT}) are blended with the given colors and made
     * transparent. In GLSL: {@code occjfxIsSelected()}, {@code occjfxIsHovered()},
     * {@code occjfxHighlight(color)}. Both null: back to OpenCascade's highlighting. Switching
     * clears the selection.
     */
    public void setShaderHighlight(HighlightStyle selected, HighlightStyle hovered) {
        boolean on = selected != null || hovered != null;
        HighlightStyle sel = selected != null ? selected : HighlightStyle.NONE;
        HighlightStyle hov = hovered != null ? hovered : HighlightStyle.NONE;
        try (Arena arena = Arena.ofConfined()) {
            boolean ok = (boolean) Fn.setShaderHighlight.invokeExact(self(), on,
                    arena.allocateFrom(JAVA_FLOAT, sel.rgbaMix()), (float) sel.transparency(),
                    arena.allocateFrom(JAVA_FLOAT, hov.rgbaMix()), (float) hov.transparency());
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Sets the GLSL programs of all attributed objects, e.g. {@link OcctShaders#sample}; null
     * restores OpenCascade's own programs. Compilation errors are printed by OpenCascade when
     * the programs are first used, {@link #checkShaders} reports them right away.
     */
    public void setShaders(OcctShaders.Sources sources) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment fv = sources == null ? MemorySegment.NULL : arena.allocateFrom(sources.faceVertex());
            MemorySegment ff = sources == null ? MemorySegment.NULL : arena.allocateFrom(sources.faceFragment());
            MemorySegment lv = sources == null ? MemorySegment.NULL : arena.allocateFrom(sources.lineVertex());
            MemorySegment lf = sources == null ? MemorySegment.NULL : arena.allocateFrom(sources.lineFragment());
            boolean ok = (boolean) Fn.setShaders.invokeExact(self(), fv, ff, lv, lf);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Compiles and links the programs given to {@link #setShaders} right away (otherwise
     * OpenCascade compiles them with the next frame and only logs errors).
     *
     * @return whether both programs are usable, with the compiler / linker messages; line numbers
     * of the messages refer to the stage sources given to {@link OcctShaders#of}
     */
    public ShaderCheck checkShaders() {
        try {
            boolean ok = (boolean) Fn.checkShaders.invokeExact(self());
            Native.check();
            String log = Native.string((MemorySegment) Fn.shaderLog.invokeExact(self()));
            return ShaderCheck.parse(ok, log);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Blending of the attributed objects: on draws them blended with the alpha the custom
     * fragment shaders write, in the transparent pass without depth writes, so hidden surfaces
     * shine through (e.g. the x-ray preset). Only while custom programs are set.
     */
    public void setShaderBlending(boolean on) {
        try {
            Fn.setShaderBlending.invokeExact(self(), on);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Lighting with shadows: on replaces the default lights by a directional sun light casting
     * shadows (shining into direction dx, dy, dz, world space), a dimmed headlight and the
     * ambient light; off restores the default lights. OpenCascade's own programs draw the
     * shadows on all objects; custom programs use {@code occjfxShadow(normal)} (see
     * {@code occjfx_attributes.glsl}).
     */
    public void setShadowLight(boolean on, double dx, double dy, double dz) {
        try {
            Fn.setShadowLight.invokeExact(self(), on, dx, dy, dz);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** Sets a float / vec2 / vec3 / vec4 uniform of the custom programs (kept when they change). */
    public void setShaderUniform(String name, float... values) {
        if (values.length < 1 || values.length > 4) {
            throw new IllegalArgumentException("1 to 4 values expected");
        }
        uniform(name, values, values.length);
    }

    /** Sets an int uniform of the custom programs. */
    public void setShaderUniform(String name, int value) {
        uniform(name, new float[]{value}, 0);
    }

    private void uniform(String name, float[] values, int nbComp) {
        try (Arena arena = Arena.ofConfined()) {
            boolean ok = (boolean) Fn.setShaderUniform.invokeExact(self(), arena.allocateFrom(name),
                    arena.allocateFrom(JAVA_FLOAT, values), nbComp);
            Native.check();
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** The entity under the mouse (dynamic highlighting) after the last frame, or null. */
    public Pick detected() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_INT, 4);
            boolean ok = (boolean) Fn.detectedInfo.invokeExact(self(), out);
            Native.check();
            return ok ? Pick.of(out.toArray(JAVA_INT)) : null;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * The 3D point (world coordinates) where the pick ray through the mouse position hits the
     * entity under the mouse first, as {x, y, z}, or null if nothing is under the mouse.
     * Evaluated like {@link #detected()} while rendering.
     */
    public double[] detectedPoint() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, 3);
            boolean ok = (boolean) Fn.detectedPoint.invokeExact(self(), out);
            Native.check();
            return ok ? out.toArray(JAVA_DOUBLE) : null;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /** The index-th selected entity, or null. */
    public Pick selected(int index) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_INT, 4);
            boolean ok = (boolean) Fn.selectedInfo.invokeExact(self(), index, out);
            Native.check();
            return ok ? Pick.of(out.toArray(JAVA_INT)) : null;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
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
