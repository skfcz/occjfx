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
