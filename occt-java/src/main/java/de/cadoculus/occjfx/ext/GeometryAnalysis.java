package de.cadoculus.occjfx.ext;

import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_Surface;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topexp.TopExp_Explorer;
import de.cadoculus.occjfx.occt.topods.TopoDS;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import de.cadoculus.occjfx.occt.topods.TopoDS_Face;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.runtime.Native;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.*;

/**
 * Intersections, distances, projections and deviations of curves and surfaces ({@code occjfx_analysis.h}).
 * <p>
 * Each query takes either edges / faces, which respect their trimming, or geometry, which is used
 * with its natural bounds. Unbounded curves and surfaces (lines, planes, cylinders, ...) are
 * rejected with an {@code OcctException}: trim them first ({@code Geom_TrimmedCurve}, or an edge /
 * face with parameter bounds).
 * Curve parameters are those of the 3D curve, (u, v) those of the surface.
 */
public final class GeometryAnalysis {

    /** Default tolerance in model units ({@code Precision::Confusion}). */
    public static final double DEFAULT_TOLERANCE = 1e-7;

    private static final int CURVE_CURVE_SIZE = 11;
    private static final int CURVE_SURFACE_SIZE = 13;
    private static final int DISTANCE_SIZE = 10;
    private static final int PROJECTION_SIZE = 7;
    private static final int SHAPE_DISTANCE_SIZE = 7;
    private static final int DEVIATION_SIZE = 11;

    /** Default number of samples per smooth piece of a curve for {@link #maxDeviation}. */
    public static final int DEFAULT_SAMPLES = 32;

    /**
     * An intersection of two curves: a point ({@code segment} false, start and end equal) or a
     * common segment. On the second curve {@code t2} belongs to {@code start}, so
     * {@code t2 > t2End} if the curves run in opposite directions.
     */
    public record CurveIntersection(boolean segment, gp_Pnt start, gp_Pnt end,
                                    double t1, double t1End, double t2, double t2End) {
    }

    /** An intersection of a curve and a surface: a point or a segment of the curve in the surface. */
    public record SurfaceIntersection(boolean segment, gp_Pnt start, gp_Pnt end, double t, double tEnd,
                                      double u, double v, double uEnd, double vEnd) {
    }

    /** Minimal distance of two curves, with the closest points and their parameters. */
    public record CurveDistance(double distance, gp_Pnt point1, gp_Pnt point2, double t1, double t2) {
    }

    /** Minimal distance of a curve and a surface, with the closest points and their parameters. */
    public record SurfaceDistance(double distance, gp_Pnt pointOnCurve, gp_Pnt pointOnSurface,
                                  double t, double u, double v) {
    }

    /** Minimal distance of two shapes, with the closest point of each. */
    public record ShapeDistance(double distance, gp_Pnt point1, gp_Pnt point2) {
    }

    /**
     * Closest point of some curves to a point.
     *
     * @param edge  the edge holding the closest point
     * @param t     curve parameter of the closest point on that edge
     * @param atEnd whether it is a free end of the curves
     */
    public record CurveProjection(double distance, gp_Pnt point, TopoDS_Edge edge, double t, boolean atEnd) {
    }

    /**
     * Closest point of a surface to a point.
     *
     * @param face       the face holding the closest point
     * @param u          surface parameters of the closest point on that face
     * @param onBoundary whether it is on the border of the surface (an edge used by one face only)
     */
    public record SurfaceProjection(double distance, gp_Pnt point, TopoDS_Face face, double u, double v,
                                    boolean onBoundary) {
    }

    /**
     * The point of some curves which is farthest from other curves.
     *
     * @param edge   the edge holding that point, with its parameter {@code t}
     * @param target the closest point on the other curves
     */
    public record CurveDeviation(double distance, gp_Pnt point, TopoDS_Edge edge, double t,
                                 CurveProjection target) {
    }

    /**
     * The point of some curves which is farthest from a surface.
     *
     * @param edge   the edge holding that point, with its parameter {@code t}
     * @param target the closest point on the surface
     */
    public record SurfaceDeviation(double distance, gp_Pnt point, TopoDS_Edge edge, double t,
                                   SurfaceProjection target) {
    }

    private static final class Fn {
        static final MethodHandle intersectCurves = Native.fn("occjfx_analysis_intersect_curves",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_DOUBLE, ADDRESS));
        static final MethodHandle intersectCurveSurface = Native.fn("occjfx_analysis_intersect_curve_surface",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_DOUBLE, ADDRESS));
        static final MethodHandle distance = Native.fn("occjfx_analysis_distance",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle shapeDistance = Native.fn("occjfx_analysis_shape_distance",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle project = Native.fn("occjfx_analysis_project",
                FunctionDescriptor.of(JAVA_INT, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle deviation = Native.fn("occjfx_analysis_deviation",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle free = Native.fn("occjfx_free", FunctionDescriptor.ofVoid(ADDRESS));
    }

    private GeometryAnalysis() {
    }

    /** Intersections of two curves with the {@link #DEFAULT_TOLERANCE}. */
    public static List<CurveIntersection> intersect(Geom_Curve first, Geom_Curve second) {
        return intersect(edge(first), edge(second), DEFAULT_TOLERANCE);
    }

    /**
     * Intersections of two edges ({@code IntTools_EdgeEdge}).
     *
     * @param tolerance distance up to which the curves count as touching, in addition to the
     *                  tolerances of the edges
     * @return the intersection points and common segments ordered by {@code t1}, empty if there are
     *         none
     */
    public static List<CurveIntersection> intersect(TopoDS_Edge first, TopoDS_Edge second, double tolerance) {
        return records(Fn.intersectCurves, first, second, tolerance, CURVE_CURVE_SIZE).stream()
                .map(r -> new CurveIntersection(r[0] != 0, point(r, 1), point(r, 4), r[7], r[8], r[9], r[10]))
                .toList();
    }

    /** Intersections of a curve and a surface with the {@link #DEFAULT_TOLERANCE}. */
    public static List<SurfaceIntersection> intersect(Geom_Curve curve, Geom_Surface surface) {
        return intersect(edge(curve), face(surface), DEFAULT_TOLERANCE);
    }

    /** Intersections of an edge and a face ({@code IntTools_EdgeFace}). */
    public static List<SurfaceIntersection> intersect(TopoDS_Edge edge, TopoDS_Face face, double tolerance) {
        return records(Fn.intersectCurveSurface, edge, face, tolerance, CURVE_SURFACE_SIZE).stream()
                .map(r -> new SurfaceIntersection(r[0] != 0, point(r, 1), point(r, 4), r[7], r[8],
                        r[9], r[10], r[11], r[12]))
                .toList();
    }

    /** Minimal distance of two curves. */
    public static CurveDistance distance(Geom_Curve first, Geom_Curve second) {
        return distance(edge(first), edge(second));
    }

    /**
     * Minimal distance of two edges ({@code BRepExtrema_DistShapeShape}), end points included.
     * If it is attained more than once, one of the solutions is returned.
     */
    public static CurveDistance distance(TopoDS_Edge first, TopoDS_Edge second) {
        double[] r = distanceValues(first, second);
        return new CurveDistance(r[0], point(r, 1), point(r, 4), r[7], r[8]);
    }

    /** Minimal distance of a curve and a surface. */
    public static SurfaceDistance distance(Geom_Curve curve, Geom_Surface surface) {
        return distance(edge(curve), face(surface));
    }

    /** Minimal distance of an edge and a face, the boundary of the face included. */
    public static SurfaceDistance distance(TopoDS_Edge edge, TopoDS_Face face) {
        double[] r = distanceValues(edge, face);
        return new SurfaceDistance(r[0], point(r, 1), point(r, 4), r[7], r[8], r[9]);
    }

    /**
     * Minimal distance of two shapes of any type ({@code BRepExtrema_DistShapeShape}), e.g. a vertex
     * and a face or two faces. Faces have to be bounded. If it is attained more than once, one of
     * the solutions is returned.
     */
    public static ShapeDistance shapeDistance(TopoDS_Shape first, TopoDS_Shape second) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, SHAPE_DISTANCE_SIZE);
            int ignored = (int) Fn.shapeDistance.invokeExact(Native.ref(first, "first"),
                    Native.ref(second, "second"), out);
            Native.check();
            double[] r = out.toArray(JAVA_DOUBLE);
            return new ShapeDistance(r[0], point(r, 1), point(r, 4));
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Projects a point onto curves: the closest point of all edges of a shape (an edge, a wire or
     * a compound of edges), end points included.
     */
    public static CurveProjection projectOnCurve(gp_Pnt point, TopoDS_Shape curves) {
        requireNoFaces(curves);
        Projected p = project(point, curves);
        double[] r = p.values;
        return new CurveProjection(r[0], point(r, 1), TopoDS.edge(p.support), r[4], r[6] != 0);
    }

    /** Projects a point onto a curve. */
    public static CurveProjection projectOnCurve(gp_Pnt point, Geom_Curve curve) {
        return projectOnCurve(point, edge(curve));
    }

    /**
     * Projects a point onto a surface: the closest point of all faces of a shape (a face, a sewn
     * shell or a compound of faces), respecting their trimming, holes included.
     */
    public static SurfaceProjection projectOnSurface(gp_Pnt point, TopoDS_Shape faces) {
        requireFaces(faces);
        Projected p = project(point, faces);
        double[] r = p.values;
        return new SurfaceProjection(r[0], point(r, 1), TopoDS.face(p.support), r[4], r[5], r[6] != 0);
    }

    /** Projects a point onto a surface. */
    public static SurfaceProjection projectOnSurface(gp_Pnt point, Geom_Surface surface) {
        return projectOnSurface(point, face(surface));
    }

    /**
     * The largest distance of the points of some curves to other curves, to check that the first
     * lie on the second within a tolerance. It is one directed: to check that two contours match,
     * call it both ways.
     * <p>
     * The curves are sampled and the local maxima refined, so a deviation narrower than the sample
     * spacing can be missed; raise {@code samples} for wiggly curves.
     *
     * @param curves  an edge, wire or compound of edges
     * @param target  an edge, wire or compound of edges
     * @param samples samples on each smooth piece of an edge, at least 2
     */
    public static CurveDeviation maxDeviationFromCurves(TopoDS_Shape curves, TopoDS_Shape target, int samples) {
        requireNoFaces(target);
        Deviated d = deviation(curves, target, samples);
        double[] r = d.values;
        return new CurveDeviation(r[0], point(r, 1), d.edge, r[7], new CurveProjection(r[0], point(r, 4),
                TopoDS.edge(d.support), r[8], r[10] != 0));
    }

    /** {@link #maxDeviationFromCurves} with the {@link #DEFAULT_SAMPLES}. */
    public static CurveDeviation maxDeviationFromCurves(TopoDS_Shape curves, TopoDS_Shape target) {
        return maxDeviationFromCurves(curves, target, DEFAULT_SAMPLES);
    }

    /**
     * The largest distance of the points of some curves to a surface, to check that they lie on it
     * within a tolerance. Sampled like {@link #maxDeviationFromCurves}.
     *
     * @param curves  an edge, wire or compound of edges
     * @param faces   a face, sewn shell or compound of faces
     * @param samples samples on each smooth piece of an edge, at least 2
     */
    public static SurfaceDeviation maxDeviationFromSurface(TopoDS_Shape curves, TopoDS_Shape faces, int samples) {
        requireFaces(faces);
        Deviated d = deviation(curves, faces, samples);
        double[] r = d.values;
        return new SurfaceDeviation(r[0], point(r, 1), d.edge, r[7], new SurfaceProjection(r[0], point(r, 4),
                TopoDS.face(d.support), r[8], r[9], r[10] != 0));
    }

    /** {@link #maxDeviationFromSurface} with the {@link #DEFAULT_SAMPLES}. */
    public static SurfaceDeviation maxDeviationFromSurface(TopoDS_Shape curves, TopoDS_Shape faces) {
        return maxDeviationFromSurface(curves, faces, DEFAULT_SAMPLES);
    }

    private static boolean hasFaces(TopoDS_Shape shape) {
        Objects.requireNonNull(shape, "target must not be null");
        try (TopExp_Explorer faces = new TopExp_Explorer(shape, TopAbs_ShapeEnum.TopAbs_FACE)) {
            return faces.more();
        }
    }

    private static void requireFaces(TopoDS_Shape shape) {
        if (!hasFaces(shape)) {
            throw new IllegalArgumentException("expected a shape with faces");
        }
    }

    private static void requireNoFaces(TopoDS_Shape shape) {
        if (hasFaces(shape)) {
            throw new IllegalArgumentException("expected a shape of edges, got faces");
        }
    }

    private record Projected(double[] values, TopoDS_Shape support) {
    }

    private record Deviated(double[] values, TopoDS_Edge edge, TopoDS_Shape support) {
    }

    private static Projected project(gp_Pnt point, TopoDS_Shape target) {
        Objects.requireNonNull(point, "point must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, PROJECTION_SIZE);
            MemorySegment support = arena.allocate(ADDRESS);
            int ignored = (int) Fn.project.invokeExact(point.x(), point.y(), point.z(),
                    Native.ref(target, "target"), out, support);
            Native.check();
            return new Projected(out.toArray(JAVA_DOUBLE), TopoDS_Shape.fromOwned(support.get(ADDRESS, 0)));
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    private static Deviated deviation(TopoDS_Shape curves, TopoDS_Shape target, int samples) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, DEVIATION_SIZE);
            MemorySegment edge = arena.allocate(ADDRESS);
            MemorySegment support = arena.allocate(ADDRESS);
            int ignored = (int) Fn.deviation.invokeExact(Native.ref(curves, "curves"), Native.ref(target, "target"),
                    samples, out, edge, support);
            Native.check();
            return new Deviated(out.toArray(JAVA_DOUBLE),
                    TopoDS.edge(TopoDS_Shape.fromOwned(edge.get(ADDRESS, 0))),
                    TopoDS_Shape.fromOwned(support.get(ADDRESS, 0)));
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    private static TopoDS_Edge edge(Geom_Curve curve) {
        try (BRepBuilderAPI_MakeEdge maker = new BRepBuilderAPI_MakeEdge(curve)) {
            return maker.edge();
        }
    }

    private static TopoDS_Face face(Geom_Surface surface) {
        try (BRepBuilderAPI_MakeFace maker = new BRepBuilderAPI_MakeFace(surface, DEFAULT_TOLERANCE)) {
            return maker.face();
        }
    }

    private static List<double[]> records(MethodHandle function, TopoDS_Shape first, TopoDS_Shape second,
                                          double tolerance, int size) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(ADDRESS);
            int count = (int) function.invokeExact(Native.ref(first, "first"), Native.ref(second, "second"),
                    tolerance, out);
            Native.check();
            List<double[]> result = new ArrayList<>(count);
            MemorySegment values = out.get(ADDRESS, 0);
            if (count > 0) {
                try {
                    MemorySegment all = values.reinterpret((long) count * size * JAVA_DOUBLE.byteSize());
                    for (int i = 0; i < count; i++) {
                        result.add(all.asSlice((long) i * size * JAVA_DOUBLE.byteSize(),
                                size * JAVA_DOUBLE.byteSize()).toArray(JAVA_DOUBLE));
                    }
                } finally {
                    Fn.free.invokeExact(values);
                }
            }
            return result;
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    private static double[] distanceValues(TopoDS_Shape edge, TopoDS_Shape other) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(JAVA_DOUBLE, DISTANCE_SIZE);
            int ignored = (int) Fn.distance.invokeExact(Native.ref(edge, "edge"), Native.ref(other, "other"), out);
            Native.check();
            return out.toArray(JAVA_DOUBLE);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    private static gp_Pnt point(double[] values, int offset) {
        return new gp_Pnt(values[offset], values[offset + 1], values[offset + 2]);
    }
}
