/*
 * occjfx geometry analysis: intersections and minimal distances of edges and faces. The OCCT
 * results live in NCollection containers, which the generated binding does not map, so they are
 * returned as flat arrays of doubles.
 *
 * Curve parameters are those of the 3D curve of the edge, (u, v) those of the surface of the face.
 */
#ifndef OCCJFX_ANALYSIS_H
#define OCCJFX_ANALYSIS_H

#include "occjfx_runtime.h"

OCCJFX_EXTERN_C_BEGIN

/** Values per record of occjfx_analysis_intersect_curves: kind, start xyz, end xyz, t1, t1End, t2, t2End */
#define OCCJFX_CURVE_CURVE_SIZE 11
/** Values per record of occjfx_analysis_intersect_curve_surface: kind, start xyz, end xyz, t, tEnd, u, v, uEnd, vEnd */
#define OCCJFX_CURVE_SURFACE_SIZE 13
/** Values of occjfx_analysis_distance: distance, point1 xyz, point2 xyz, t1, t2 or u, v (0 for an edge) */
#define OCCJFX_DISTANCE_SIZE 10

/**
 * Intersections of two edges (IntTools_EdgeEdge). kind is 0 for a point (start = end) and 1 for
 * an overlapping segment; t2 belongs to the start point, so t2 > t2End if the edges run in
 * opposite directions.
 *
 * @param tolerance distance up to which the curves count as touching, in addition to the edge
 *                  tolerances
 * @param records   receives count * OCCJFX_CURVE_CURVE_SIZE values (release with occjfx_free),
 *                  NULL if there is no intersection
 * @return the number of records, or -1 on failure (see occjfx_last_error)
 */
OCCJFX_API int32_t occjfx_analysis_intersect_curves(const occ_TopoDS_Shape* edge1,
                                                    const occ_TopoDS_Shape* edge2,
                                                    double                  tolerance,
                                                    double**                records);

/** Intersections of an edge and a face (IntTools_EdgeFace), like occjfx_analysis_intersect_curves. */
OCCJFX_API int32_t occjfx_analysis_intersect_curve_surface(const occ_TopoDS_Shape* edge,
                                                           const occ_TopoDS_Shape* face,
                                                           double                  tolerance,
                                                           double**                records);

/**
 * Minimal distance of an edge to an edge or a face (BRepExtrema_DistShapeShape). If it is
 * attained more than once, one of the solutions is returned.
 *
 * @param result OCCJFX_DISTANCE_SIZE values
 * @return the number of solutions found, or -1 on failure
 */
OCCJFX_API int32_t occjfx_analysis_distance(const occ_TopoDS_Shape* edge,
                                            const occ_TopoDS_Shape* other,
                                            double*                 result);

/** Values of occjfx_analysis_shape_distance: distance, point1 xyz, point2 xyz */
#define OCCJFX_SHAPE_DISTANCE_SIZE 7

/**
 * Minimal distance of two shapes of any type, e.g. vertex and face or two faces
 * (BRepExtrema_DistShapeShape). If it is attained more than once, one of the solutions is
 * returned.
 *
 * @param result OCCJFX_SHAPE_DISTANCE_SIZE values
 * @return the number of solutions found, or -1 on failure
 */
OCCJFX_API int32_t occjfx_analysis_shape_distance(const occ_TopoDS_Shape* first,
                                                  const occ_TopoDS_Shape* second,
                                                  double*                 result);

/** Values of occjfx_analysis_project: distance, point xyz, t or u, v (0 for an edge), on boundary */
#define OCCJFX_PROJECTION_SIZE 7
/** Values of occjfx_analysis_deviation: distance, curve point xyz, target point xyz, curve t, t or u, v, on boundary */
#define OCCJFX_DEVIATION_SIZE 11

/**
 * Closest point of a target to a point. The target is a shape without solids: if it has faces,
 * the point is projected onto them, otherwise onto its edges (e.g. a wire).
 *
 * "on boundary" is 1 if the closest point is on the border of the target: on an edge used by
 * only one face (seams do not count; sew patches first), or at a free end of the curves.
 *
 * @param result  OCCJFX_PROJECTION_SIZE values
 * @param support receives the face or edge of the closest point (a new shape)
 * @return 0, or -1 on failure
 */
OCCJFX_API int32_t occjfx_analysis_project(double                  x,
                                           double                  y,
                                           double                  z,
                                           const occ_TopoDS_Shape* target,
                                           double*                 result,
                                           occ_TopoDS_Shape**      support);

/**
 * Largest distance of the points of some curves (all edges of a shape) to a target, see
 * occjfx_analysis_project. The curves are sampled and the local maxima refined: a deviation
 * narrower than the sample spacing can be missed.
 *
 * @param samples number of samples on each smooth piece (C2 interval) of an edge, at least 2
 * @param result  OCCJFX_DEVIATION_SIZE values
 * @param edge    receives the edge of the curve point (a new shape)
 * @param support receives the face or edge of the target point (a new shape)
 * @return 0, or -1 on failure
 */
OCCJFX_API int32_t occjfx_analysis_deviation(const occ_TopoDS_Shape* curves,
                                             const occ_TopoDS_Shape* target,
                                             int32_t                 samples,
                                             double*                 result,
                                             occ_TopoDS_Shape**      edge,
                                             occ_TopoDS_Shape**      support);

OCCJFX_EXTERN_C_END

#endif
