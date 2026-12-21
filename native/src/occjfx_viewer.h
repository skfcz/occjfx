/*
 * occjfx offscreen viewer: renders OpenCascade (AIS / V3d / OpenGl) scenes into an
 * offscreen framebuffer and copies the pixels into memory owned by the caller, e.g. the
 * buffer of a JavaFX WritableImage (PixelBuffer, BGRA premultiplied).
 *
 * Hand written companion of the generated binding: shapes are passed as the opaque
 * occ_TopoDS_Shape pointers of the generated C layer.
 *
 * All functions of one viewer must be called from the same thread (the one that created it):
 * the viewer owns an OpenGL context that is made current on that thread.
 */
#ifndef OCCJFX_VIEWER_H
#define OCCJFX_VIEWER_H

#include "occjfx_runtime.h"

OCCJFX_EXTERN_C_BEGIN

typedef struct occjfx_viewer occjfx_viewer;

/* mouse buttons (bit set) */
#define OCCJFX_MOUSE_LEFT 1
#define OCCJFX_MOUSE_MIDDLE 2
#define OCCJFX_MOUSE_RIGHT 4
/* keyboard modifiers (bit set) */
#define OCCJFX_MOD_SHIFT 1
#define OCCJFX_MOD_CTRL 2
#define OCCJFX_MOD_ALT 4
#define OCCJFX_MOD_META 8

/* display modes */
#define OCCJFX_WIREFRAME 0
#define OCCJFX_SHADED 1

/* standard view orientations (subset of V3d_TypeOfOrientation) */
#define OCCJFX_VIEW_ISO 0
#define OCCJFX_VIEW_FRONT 1
#define OCCJFX_VIEW_BACK 2
#define OCCJFX_VIEW_TOP 3
#define OCCJFX_VIEW_BOTTOM 4
#define OCCJFX_VIEW_LEFT 5
#define OCCJFX_VIEW_RIGHT 6

/**
 * Creates a viewer with an offscreen framebuffer of the given size (pixels).
 * Returns NULL on failure (see occjfx_last_error), e.g. without an X11 display.
 */
OCCJFX_API occjfx_viewer* occjfx_viewer_create(int32_t width, int32_t height);
OCCJFX_API void           occjfx_viewer_destroy(occjfx_viewer* viewer);

/** Resizes the framebuffer. */
OCCJFX_API bool    occjfx_viewer_resize(occjfx_viewer* viewer, int32_t width, int32_t height);
OCCJFX_API int32_t occjfx_viewer_width(const occjfx_viewer* viewer);
OCCJFX_API int32_t occjfx_viewer_height(const occjfx_viewer* viewer);

/* ---- scene ------------------------------------------------------------------------------ */

/**
 * Displays a shape (copied by the viewer) with an RGB color (0..1) and transparency (0..1).
 * Returns an object id > 0, or 0 on failure.
 */
OCCJFX_API int32_t occjfx_viewer_display(occjfx_viewer*         viewer,
                                         const occ_TopoDS_Shape* shape,
                                         double                  r,
                                         double                  g,
                                         double                  b,
                                         double                  transparency,
                                         int32_t                 displayMode);
/**
 * Displays a text label (UTF-8) at a 3D point. The text always faces the camera ("billboard")
 * and keeps its height in pixels when zooming. hAlign: 0 left, 1 center, 2 right of the point;
 * vAlign: 0 bottom, 1 center, 2 top at the point. Labels are never picked or highlighted.
 * Returns an object id > 0 (remove it with occjfx_viewer_remove), or 0 on failure.
 */
OCCJFX_API int32_t occjfx_viewer_display_text(occjfx_viewer* viewer,
                                              double         x,
                                              double         y,
                                              double         z,
                                              const char*    text,
                                              double         r,
                                              double         g,
                                              double         b,
                                              double         height,
                                              int32_t        hAlign,
                                              int32_t        vAlign);
/**
 * Displays an interactive object created through the binding (AIS_TextLabel, PrsDim_LengthDimension,
 * AIS_Trihedron, ...). The viewer keeps its own reference. displayMode < 0: the object's
 * (default) display mode. selectable: activates the object's default selection mode 0, so it is
 * highlighted and picked as a whole. Change the object only on the viewer thread and call
 * occjfx_viewer_redisplay afterwards. Returns an object id > 0, or 0 on failure.
 */
OCCJFX_API int32_t occjfx_viewer_display_object(occjfx_viewer*             viewer,
                                                occ_AIS_InteractiveObject* object,
                                                int32_t                    displayMode,
                                                bool                       selectable);
/**
 * Links an object's attributes to the viewer's default attributes without displaying it (display
 * does this as well). Needed before setters that read the default aspects, e.g.
 * AIS_Plane::SetSize, which crash on an object that was never displayed or attached.
 */
OCCJFX_API void    occjfx_viewer_attach(occjfx_viewer* viewer, occ_AIS_InteractiveObject* object);
/** Recomputes the presentation of a displayed object after its properties were changed. */
OCCJFX_API bool    occjfx_viewer_redisplay(occjfx_viewer* viewer, int32_t id);
/**
 * The interactive object behind an id (shapes shown with occjfx_viewer_display included), with a
 * new reference for the caller (release it with occ_AIS_InteractiveObject__delete); NULL if unknown.
 */
OCCJFX_API occ_AIS_InteractiveObject* occjfx_viewer_object(occjfx_viewer* viewer, int32_t id);
OCCJFX_API bool    occjfx_viewer_remove(occjfx_viewer* viewer, int32_t id);
OCCJFX_API bool    occjfx_viewer_set_color(occjfx_viewer* viewer, int32_t id, double r, double g, double b);
OCCJFX_API bool    occjfx_viewer_set_transparency(occjfx_viewer* viewer, int32_t id, double transparency);
OCCJFX_API bool    occjfx_viewer_set_object_display_mode(occjfx_viewer* viewer, int32_t id, int32_t mode);
OCCJFX_API void    occjfx_viewer_clear(occjfx_viewer* viewer);
/** Default display mode (OCCJFX_WIREFRAME / OCCJFX_SHADED) for all objects. */
OCCJFX_API void    occjfx_viewer_set_display_mode(occjfx_viewer* viewer, int32_t mode);
/** Draws face boundaries (edges) on shaded shapes. */
OCCJFX_API void    occjfx_viewer_set_edges_visible(occjfx_viewer* viewer, bool visible);

/* ---- camera & appearance ---------------------------------------------------------------- */

OCCJFX_API void occjfx_viewer_fit_all(occjfx_viewer* viewer);
OCCJFX_API void occjfx_viewer_set_view(occjfx_viewer* viewer, int32_t orientation);
OCCJFX_API void occjfx_viewer_set_perspective(occjfx_viewer* viewer, bool perspective);
/** Vertical gradient background (RGB 0..1). */
OCCJFX_API void occjfx_viewer_set_background(occjfx_viewer* viewer,
                                             double         topR,
                                             double         topG,
                                             double         topB,
                                             double         bottomR,
                                             double         bottomG,
                                             double         bottomB);
OCCJFX_API void occjfx_viewer_set_axes_visible(occjfx_viewer* viewer, bool visible);

/**
 * Sets the camera explicitly, e.g. to follow the camera of another 3D toolkit that draws on top
 * of the OCCT image. The up direction is orthogonalized against the view direction.
 *
 * @param perspective true: perspective projection with a vertical field of view of fovyOrHeight
 *                    degrees; false: orthographic projection showing fovyOrHeight model units
 *                    vertically
 */
OCCJFX_API void occjfx_viewer_set_camera(occjfx_viewer* viewer,
                                         double         eyeX,
                                         double         eyeY,
                                         double         eyeZ,
                                         double         centerX,
                                         double         centerY,
                                         double         centerZ,
                                         double         upX,
                                         double         upY,
                                         double         upZ,
                                         double         fovyOrHeight,
                                         bool           perspective);
/**
 * Current camera: out[0..2] eye, out[3..5] center, out[6..8] up, out[9] vertical field of view
 * (degrees), out[10] orthographic view height (model units), out[11] 1 if perspective else 0.
 */
OCCJFX_API void occjfx_viewer_get_camera(occjfx_viewer* viewer, double* out12);
/**
 * Bounding box of all displayed objects: out[0..2] min, out[3..5] max.
 * Returns false if nothing is displayed.
 */
OCCJFX_API bool occjfx_viewer_bounding_box(occjfx_viewer* viewer, double* out6);
OCCJFX_API void occjfx_viewer_set_antialiasing(occjfx_viewer* viewer, int32_t samples);

/* ---- input (navigation: left = rotate, middle = pan, right = zoom, wheel = zoom) ---------- */

/** Mouse moved; buttons = currently pressed OCCJFX_MOUSE_* bits. Returns true if a redraw is needed. */
OCCJFX_API bool occjfx_viewer_mouse_move(occjfx_viewer* viewer,
                                         int32_t        x,
                                         int32_t        y,
                                         int32_t        buttons,
                                         int32_t        modifiers);
/** Button pressed or released; buttons = the new set of pressed buttons. */
OCCJFX_API bool occjfx_viewer_mouse_buttons(occjfx_viewer* viewer,
                                            int32_t        x,
                                            int32_t        y,
                                            int32_t        buttons,
                                            int32_t        modifiers);
/** Mouse wheel; delta in notches (positive = zoom in). */
OCCJFX_API bool occjfx_viewer_mouse_scroll(occjfx_viewer* viewer, int32_t x, int32_t y, double delta);

/**
 * Enables (default) or disables the mouse navigation (rotate / pan / zoom) of the viewer. With
 * navigation disabled, forwarded mouse events still highlight (hover) and select (click), e.g.
 * when the camera is controlled from outside with occjfx_viewer_set_camera.
 */
OCCJFX_API void occjfx_viewer_set_navigation_enabled(occjfx_viewer* viewer, bool enabled);

/* ---- selection -------------------------------------------------------------------------- */

/** Selection granularity: -1 = whole objects, otherwise a TopAbs_ShapeEnum (e.g. 4 = FACE). */
OCCJFX_API void              occjfx_viewer_set_selection_mode(occjfx_viewer* viewer, int32_t shapeType);
/** Number of selected (sub-)shapes. */
OCCJFX_API int32_t           occjfx_viewer_selection_count(occjfx_viewer* viewer);
/** Copy of the i-th selected (sub-)shape (owned by the caller, release with occ_TopoDS_Shape__delete). */
OCCJFX_API occ_TopoDS_Shape* occjfx_viewer_selected_shape(occjfx_viewer* viewer, int32_t index);
/** Object id of the i-th selected entity (0 if none). */
OCCJFX_API int32_t           occjfx_viewer_selected_id(occjfx_viewer* viewer, int32_t index);
OCCJFX_API void              occjfx_viewer_clear_selection(occjfx_viewer* viewer);

/* ---- user attributes for custom shaders ------------------------------------------------- */
/*
 * Attribute values live in one table per viewer: records of k vec4 (4 floats each). Objects
 * displayed with occjfx_viewer_display_attributed carry a record number per face and per edge
 * (default: the record of the object); custom GLSL programs read the values of their record
 * from the table (texture occSampler0, vertex attribute occjfxRecord). See README "User
 * attributes and custom shaders".
 */

/** Sub-shape types for records and picking (TopAbs_ShapeEnum codes). */
#define OCCJFX_SUBSHAPE_NONE -1
#define OCCJFX_SUBSHAPE_FACE 4
#define OCCJFX_SUBSHAPE_EDGE 6

/**
 * Displays a shape whose faces and edges carry attribute records (initially all = record).
 * Arguments otherwise as occjfx_viewer_display. Returns the object id (> 0) or 0.
 */
OCCJFX_API int32_t occjfx_viewer_display_attributed(occjfx_viewer*          viewer,
                                                    const occ_TopoDS_Shape* shape,
                                                    double                  r,
                                                    double                  g,
                                                    double                  b,
                                                    double                  transparency,
                                                    int32_t                 displayMode,
                                                    int32_t                 record);
/** Number of faces (OCCJFX_SUBSHAPE_FACE) or edges (OCCJFX_SUBSHAPE_EDGE) of an attributed object. */
OCCJFX_API int32_t occjfx_viewer_sub_shape_count(occjfx_viewer* viewer, int32_t id, int32_t subShapeType);
/**
 * Copy of the index-th face / edge (0-based, TopExp::MapShapes order) of an attributed object,
 * NULL if out of range (owned by the caller, release with occ_TopoDS_Shape__delete).
 */
OCCJFX_API occ_TopoDS_Shape* occjfx_viewer_sub_shape(occjfx_viewer* viewer, int32_t id, int32_t subShapeType, int32_t index);
/**
 * Sets the record of each face or edge of an attributed object; records[i] belongs to the i-th
 * face / edge in TopExp::MapShapes order, -1 = the object's record. Rebuilds the presentation.
 */
OCCJFX_API bool    occjfx_viewer_set_sub_shape_records(occjfx_viewer* viewer,
                                                       int32_t        id,
                                                       int32_t        subShapeType,
                                                       const int32_t* records,
                                                       int32_t        count);
/** Sets the record of a whole attributed object (faces / edges without own record). */
OCCJFX_API bool    occjfx_viewer_set_record(occjfx_viewer* viewer, int32_t id, int32_t record);
/**
 * Uploads the attribute table: nbRecords records of nbVec4 vec4 each (data: nbRecords * nbVec4 * 4
 * floats, record-major). Only the texture changes, presentations are not rebuilt.
 */
OCCJFX_API bool    occjfx_viewer_set_attribute_table(occjfx_viewer* viewer,
                                                     const float*   data,
                                                     int32_t        nbRecords,
                                                     int32_t        nbVec4);
/**
 * Highlighting of attributed objects by the custom shaders instead of OpenCascade's highlight
 * presentations: selected / hovered faces and edges get state bits that the shader reads
 * (occjfxIsSelected(), occjfxIsHovered()). The sample shaders blend rgb of the colors into the
 * entity color by the amount a and make them transparent by the given transparency (0..1).
 * Switching on or off clears the selection.
 */
OCCJFX_API bool    occjfx_viewer_set_shader_highlight(occjfx_viewer* viewer,
                                                      bool           on,
                                                      const float*   selectedRgbaMix,
                                                      float          selectedTransparency,
                                                      const float*   hoveredRgbaMix,
                                                      float          hoveredTransparency);
/**
 * Sets the GLSL programs of attributed objects: faces (triangles) and lines (edges, wires).
 * Sources are shader bodies without #version; OCCT adds its declarations (occVertex,
 * occMaterial_*, occLight_*, ...) in front. NULL or empty sources restore OCCT's own programs.
 * Compilation errors are reported by OCCT's messenger when the program is first used.
 */
OCCJFX_API bool    occjfx_viewer_set_shaders(occjfx_viewer* viewer,
                                             const char*    faceVertex,
                                             const char*    faceFragment,
                                             const char*    lineVertex,
                                             const char*    lineFragment);
/** Sets a uniform of the custom programs: nbComp 1..4 floats, 0 = int (value[0]). */
OCCJFX_API bool    occjfx_viewer_set_shader_uniform(occjfx_viewer* viewer,
                                                    const char*    name,
                                                    const float*   value,
                                                    int32_t        nbComp);

/**
 * Compiles and links the current custom programs (occjfx_viewer_set_shaders) right away instead
 * of at the next frame. Returns true if both programs (or none) are usable. The compiler and
 * linker messages are kept, see occjfx_viewer_shader_log.
 */
OCCJFX_API bool        occjfx_viewer_check_shaders(occjfx_viewer* viewer);
/** Messages of the last occjfx_viewer_check_shaders ("" if there were none). */
OCCJFX_API const char* occjfx_viewer_shader_log(occjfx_viewer* viewer);

/**
 * Lighting with shadows: on replaces the default lights (headlight + ambient) by a directional
 * "sun" light casting shadows (direction dx, dy, dz: where the light shines to, world space), a
 * dimmed headlight and the ambient light. The sun is the first light (light index 0 and shadow
 * map 0 in GLSL; the custom programs get the int uniform occjfxShadowLight = 0, -1 when off).
 * Off restores the default lights.
 */
/**
 * Blending of the attributed objects: on draws them in the transparent pass (blended with the
 * alpha the custom fragment shaders write, no depth writes, so hidden surfaces shine through),
 * e.g. for an x-ray look. Only while custom programs are set.
 */
OCCJFX_API void        occjfx_viewer_set_shader_blending(occjfx_viewer* viewer, bool on);

OCCJFX_API void        occjfx_viewer_set_shadow_light(occjfx_viewer* viewer, bool on, double dx, double dy, double dz);

/*
 * Pick information: out4[0] object id (0 = nothing), out4[1] sub-shape type
 * (OCCJFX_SUBSHAPE_*), out4[2] 0-based face / edge index (-1 = whole object), out4[3] record
 * (-1 for objects without attributes).
 */
/** The entity under the mouse (dynamic highlighting), returns false if there is none. */
OCCJFX_API bool    occjfx_viewer_detected_info(occjfx_viewer* viewer, int32_t* out4);
/**
 * The 3D point (world coordinates) on the entity under the mouse, i.e. where the pick ray
 * through the last mouse position hits the detected entity first. Returns false if nothing is
 * under the mouse. Valid after the frame that evaluated the mouse position was rendered.
 */
OCCJFX_API bool    occjfx_viewer_detected_point(occjfx_viewer* viewer, double* out3);
/** The i-th selected entity, returns false if out of range. */
OCCJFX_API bool    occjfx_viewer_selected_info(occjfx_viewer* viewer, int32_t index, int32_t* out4);

/* ---- rendering -------------------------------------------------------------------------- */

/**
 * Applies pending input, renders the scene and copies the image into dst as BGRA
 * (premultiplied, opaque), top row first. dst must hold height * stride bytes, stride >= 4 * width.
 */
OCCJFX_API bool occjfx_viewer_render(occjfx_viewer* viewer, void* dst, int32_t stride);
/** True if the scene changed or an animation is running (another frame should be rendered). */
OCCJFX_API bool occjfx_viewer_needs_render(occjfx_viewer* viewer);
/** OpenGL vendor / renderer / version of the viewer's context. */
OCCJFX_API const char* occjfx_viewer_gl_info(occjfx_viewer* viewer);

OCCJFX_EXTERN_C_END

#endif
