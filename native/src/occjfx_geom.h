/*
 * occjfx geometry helpers: constructors that take OCCT container types (TColgp_Array2OfPnt,
 * TColStd_Array1OfReal, ...) which the generated binding does not map. The data is passed as
 * flat C arrays instead.
 *
 * Hand written companion of the generated binding: results use the opaque types of the
 * generated C layer, i.e. Geom objects are returned with one reference (release with
 * occ_Geom_*__delete, in Java: Geom_Surface.fromOwned / Geom_Curve.fromOwned), shapes are
 * returned as new heap objects (release with occ_TopoDS_Shape__delete).
 */
#ifndef OCCJFX_GEOM_H
#define OCCJFX_GEOM_H

#include "occjfx_runtime.h"

OCCJFX_EXTERN_C_BEGIN

/**
 * Creates a (rational) B-spline curve.
 *
 * @param nbPoles  number of control points
 * @param poles    nbPoles * 3 coordinates (x, y, z)
 * @param weights  nbPoles weights, or NULL for a non rational curve
 * @param nbKnots  length of the flat knot vector (knots repeated by multiplicity, i.e.
 *                 nbPoles + degree + 1 for a non periodic curve)
 * @param knots    the flat knot vector, non decreasing
 * @param degree   the degree
 * @return a Geom_BSplineCurve as Geom_Curve, or NULL on failure (see occjfx_last_error)
 */
OCCJFX_API occ_Geom_Curve* occjfx_geom_bspline_curve(int32_t       nbPoles,
                                                     const double* poles,
                                                     const double* weights,
                                                     int32_t       nbKnots,
                                                     const double* knots,
                                                     int32_t       degree);

/**
 * Creates a (rational) B-spline surface.
 *
 * @param nbUPoles, nbVPoles number of control points in u and v direction
 * @param poles    nbUPoles * nbVPoles * 3 coordinates, u major: point (i, j) starts at
 *                 index (i * nbVPoles + j) * 3
 * @param weights  nbUPoles * nbVPoles weights (same order), or NULL for a non rational surface
 * @param nbUKnots, uKnots flat knot vector in u (nbUPoles + uDegree + 1 values)
 * @param nbVKnots, vKnots flat knot vector in v
 * @return a Geom_BSplineSurface as Geom_Surface, or NULL on failure
 */
OCCJFX_API occ_Geom_Surface* occjfx_geom_bspline_surface(int32_t       nbUPoles,
                                                         int32_t       nbVPoles,
                                                         const double* poles,
                                                         const double* weights,
                                                         int32_t       nbUKnots,
                                                         const double* uKnots,
                                                         int32_t       nbVKnots,
                                                         const double* vKnots,
                                                         int32_t       uDegree,
                                                         int32_t       vDegree);

/**
 * Creates a face on a surface, bounded by a wire given in 3D (edges without curves on the
 * surface, e.g. a boundary read from a file). The 2D curves are computed and the face is
 * repaired with ShapeFix_Face. Without a wire (NULL) the natural bounds of the surface are used.
 *
 * @param tolerance tolerance used for sewing the boundary to the surface (model units)
 * @return a new TopoDS_Face as TopoDS_Shape, or NULL on failure
 */
OCCJFX_API occ_TopoDS_Shape* occjfx_geom_bounded_face(const occ_Geom_Surface* surface,
                                                      const occ_TopoDS_Wire*  wire,
                                                      double                  tolerance);

/**
 * Connects edges given in any order and orientation to a wire (ShapeAnalysis_FreeBounds), closing
 * gaps up to the tolerance. If the edges form more than one wire, the one with the most edges is
 * returned. Returns a new TopoDS_Wire as TopoDS_Shape, or NULL on failure.
 */
OCCJFX_API occ_TopoDS_Shape* occjfx_geom_connect_edges(const occ_TopoDS_Shape* const* edges,
                                                       int32_t                       nbEdges,
                                                       double                        tolerance);

/**
 * Sews faces (e.g. the patches of a surface collection) to shells; returns the sewn shape
 * (a shell, or a compound if the faces do not form one shell), or NULL on failure.
 */
OCCJFX_API occ_TopoDS_Shape* occjfx_geom_sew(const occ_TopoDS_Shape* const* shapes,
                                             int32_t                       nbShapes,
                                             double                        tolerance);

OCCJFX_EXTERN_C_END

#endif
