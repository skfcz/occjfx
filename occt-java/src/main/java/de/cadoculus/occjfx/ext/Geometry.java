package de.cadoculus.occjfx.ext;

import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_Surface;
import de.cadoculus.occjfx.occt.topods.TopoDS;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;
import de.cadoculus.occjfx.runtime.Native;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;

/**
 * Hand written geometry helpers ({@code occjfx_geom.h}) for constructors that take OCCT
 * containers ({@code NCollection_Array1/2}), which the generated binding does not map: the data
 * is passed as flat Java arrays.
 */
public final class Geometry {

    private static final class Fn {
        static final MethodHandle bsplineCurve = Native.fn("occjfx_geom_bspline_curve",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT));
        static final MethodHandle bsplineSurface = Native.fn("occjfx_geom_bspline_surface",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT,
                        ADDRESS, JAVA_INT, JAVA_INT));
        static final MethodHandle boundedFace = Native.fn("occjfx_geom_bounded_face",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_DOUBLE));
        static final MethodHandle connectEdges = Native.fn("occjfx_geom_connect_edges",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_DOUBLE));
        static final MethodHandle sew = Native.fn("occjfx_geom_sew",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_DOUBLE));
    }

    private Geometry() {
    }

    /**
     * Creates a (rational) B-spline curve ({@code Geom_BSplineCurve}).
     *
     * @param poles   control points as x, y, z triples
     * @param weights one weight per control point, or null for a non rational curve
     * @param knots   the flat knot vector (#poles + degree + 1 values, repeated by multiplicity)
     * @param degree  the degree
     */
    public static Geom_Curve bsplineCurve(double[] poles, double[] weights, double[] knots, int degree) {
        int n = poles.length / 3;
        if (weights != null && weights.length != n) {
            throw new IllegalArgumentException("expected " + n + " weights, got " + weights.length);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment w = weights == null ? MemorySegment.NULL : arena.allocateFrom(JAVA_DOUBLE, weights);
            MemorySegment p = (MemorySegment) Fn.bsplineCurve.invokeExact(n, arena.allocateFrom(JAVA_DOUBLE, poles),
                    w, knots.length,
                    arena.allocateFrom(JAVA_DOUBLE, knots), degree);
            Native.check();
            return Geom_Curve.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Creates a (rational) B-spline surface ({@code Geom_BSplineSurface}).
     *
     * @param nbUPoles number of control points in u
     * @param nbVPoles number of control points in v
     * @param poles    control points as x, y, z triples, u major: point (i, j) starts at
     *                 {@code (i * nbVPoles + j) * 3}
     * @param weights  weights in the same order, or null for a non rational surface
     * @param uKnots   flat knot vector in u (nbUPoles + uDegree + 1 values)
     * @param vKnots   flat knot vector in v (nbVPoles + vDegree + 1 values)
     */
    public static Geom_Surface bsplineSurface(int nbUPoles, int nbVPoles, double[] poles, double[] weights,
                                              double[] uKnots, double[] vKnots, int uDegree, int vDegree) {
        if (poles.length != nbUPoles * nbVPoles * 3) {
            throw new IllegalArgumentException("expected " + nbUPoles * nbVPoles * 3 + " coordinates, got " + poles.length);
        }
        if (weights != null && weights.length != nbUPoles * nbVPoles) {
            throw new IllegalArgumentException("expected " + nbUPoles * nbVPoles + " weights, got " + weights.length);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment w = weights == null ? MemorySegment.NULL : arena.allocateFrom(JAVA_DOUBLE, weights);
            MemorySegment p = (MemorySegment) Fn.bsplineSurface.invokeExact(nbUPoles, nbVPoles,
                    arena.allocateFrom(JAVA_DOUBLE, poles), w,
                    uKnots.length, arena.allocateFrom(JAVA_DOUBLE, uKnots),
                    vKnots.length, arena.allocateFrom(JAVA_DOUBLE, vKnots), uDegree, vDegree);
            Native.check();
            return Geom_Surface.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Creates a face on a surface bounded by a wire given in 3D only (e.g. a boundary read
     * from a file): the curves on the surface are computed and the face is repaired
     * ({@code ShapeFix_Face}). Without a wire the natural bounds of the surface are used.
     *
     * @param wire      the boundary or null
     * @param tolerance tolerance in model units
     */
    public static TopoDS_Shape boundedFace(Geom_Surface surface, TopoDS_Wire wire, double tolerance) {
        try {
            MemorySegment p = (MemorySegment) Fn.boundedFace.invokeExact(Native.ref(surface, "surface"),
                    Native.ptr(wire), tolerance);
            Native.check();
            return TopoDS_Shape.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    /**
     * Connects edges given in any order and orientation to a wire, closing gaps up to the
     * tolerance ({@code ShapeAnalysis_FreeBounds::ConnectEdgesToWires}). If the edges form several
     * wires, the one with the most edges is returned.
     */
    public static TopoDS_Wire connectEdges(List<? extends TopoDS_Shape> edges, double tolerance) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment p = (MemorySegment) Fn.connectEdges.invokeExact(addresses(arena, edges), edges.size(),
                    tolerance);
            Native.check();
            TopoDS_Shape wire = TopoDS_Shape.fromOwned(p);
            return wire == null ? null : TopoDS.wire(wire);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }

    private static MemorySegment addresses(Arena arena, List<? extends TopoDS_Shape> shapes) {
        MemorySegment array = arena.allocate(ADDRESS, Math.max(1, shapes.size()));
        for (int i = 0; i < shapes.size(); i++) {
            array.setAtIndex(ADDRESS, i, Native.ref(shapes.get(i), "shape"));
        }
        return array;
    }

    /** Sews faces to shells ({@code BRepBuilderAPI_Sewing}); returns the sewn shape. */
    public static TopoDS_Shape sew(List<? extends TopoDS_Shape> shapes, double tolerance) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment p = (MemorySegment) Fn.sew.invokeExact(addresses(arena, shapes), shapes.size(), tolerance);
            Native.check();
            return TopoDS_Shape.fromOwned(p);
        } catch (Throwable t) {
            throw Native.rethrow(t);
        }
    }
}
