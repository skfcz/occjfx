package de.cadoculus.occjfx.ext;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.occt.OcctLibrary;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.geom.Geom_Circle;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_Line;
import de.cadoculus.occjfx.occt.geom.Geom_Plane;
import de.cadoculus.occjfx.occt.geom.Geom_SphericalSurface;
import de.cadoculus.occjfx.occt.geom.Geom_TrimmedCurve;
import de.cadoculus.occjfx.occt.gp.gp_Ax2;
import de.cadoculus.occjfx.occt.gp.gp_Ax3;
import de.cadoculus.occjfx.occt.gp.gp_Dir;
import de.cadoculus.occjfx.occt.gp.gp_Pln;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import de.cadoculus.occjfx.occt.topods.TopoDS_Face;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;
import de.cadoculus.occjfx.runtime.OcctException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GeometryAnalysisTest {

    private static final double EPS = 1e-6;

    @BeforeAll
    static void verifyBinding() {
        OcctLibrary.verify();
    }

    private static TopoDS_Edge segment(double x1, double y1, double z1, double x2, double y2, double z2) {
        return new BRepBuilderAPI_MakeEdge(new gp_Pnt(x1, y1, z1), new gp_Pnt(x2, y2, z2)).edge();
    }

    private static Geom_Circle circle(double x, double radius) {
        return new Geom_Circle(new gp_Ax2(new gp_Pnt(x, 0, 0), new gp_Dir(0, 0, 1), new gp_Dir(1, 0, 0)), radius);
    }

    private static Geom_Line line(double x, double y, double z, double dx, double dy, double dz) {
        return new Geom_Line(new gp_Pnt(x, y, z), new gp_Dir(dx, dy, dz));
    }

    /** Square [0, 10] x [0, 10] in the plane z = 0. */
    private static TopoDS_Face square() {
        gp_Pln xy = new gp_Pln(new gp_Pnt(0, 0, 0), new gp_Dir(0, 0, 1));
        return new BRepBuilderAPI_MakeFace(xy, 0, 10, 0, 10).face();
    }

    private static void assertPoint(double x, double y, double z, gp_Pnt p) {
        assertEquals(x, p.x(), EPS, "x");
        assertEquals(y, p.y(), EPS, "y");
        assertEquals(z, p.z(), EPS, "z");
    }

    @Test
    void crossingSegments() {
        var hits = GeometryAnalysis.intersect(segment(0, 0, 0, 10, 0, 0), segment(3, -2, 0, 3, 5, 0), EPS);
        assertEquals(1, hits.size());
        assertFalse(hits.getFirst().segment());
        assertPoint(3, 0, 0, hits.getFirst().start());
        assertEquals(3, hits.getFirst().t1(), EPS);
        assertEquals(2, hits.getFirst().t2(), EPS);
    }

    @Test
    void segmentsSharingAnEndPoint() {
        var hits = GeometryAnalysis.intersect(segment(0, 0, 0, 10, 0, 0), segment(10, 0, 0, 10, 5, 0), EPS);
        assertEquals(1, hits.size());
        assertPoint(10, 0, 0, hits.getFirst().start());
    }

    @Test
    void toleranceDecidesWhetherSkewSegmentsTouch() {
        TopoDS_Edge a = segment(0, 0, 0, 10, 0, 0);
        TopoDS_Edge b = segment(5, -5, 0.01, 5, 5, 0.01);
        assertTrue(GeometryAnalysis.intersect(a, b, EPS).isEmpty());
        assertEquals(1, GeometryAnalysis.intersect(a, b, 0.1).size());
    }

    @Test
    void overlappingSegments() {
        TopoDS_Edge a = segment(0, 0, 0, 10, 0, 0);
        // same and opposite direction; partial, contained and containing
        double[][] others = {{4, 15}, {15, 4}, {-5, 6}, {6, -5}, {2, 7}, {7, 2}, {-5, 15}, {15, -5}};
        for (double[] o : others) {
            String label = "segment " + o[0] + " -> " + o[1];
            var hits = GeometryAnalysis.intersect(a, segment(o[0], 0, 0, o[1], 0, 0), EPS);
            assertEquals(1, hits.size(), label);
            var hit = hits.getFirst();
            assertTrue(hit.segment(), label);
            double from = Math.max(0, Math.min(o[0], o[1]));
            double to = Math.min(10, Math.max(o[0], o[1]));
            assertEquals(from, hit.start().x(), EPS, label);
            assertEquals(to, hit.end().x(), EPS, label);
            assertEquals(from, hit.t1(), EPS, label);
            assertEquals(to, hit.t1End(), EPS, label);
            assertEquals(Math.abs(from - o[0]), hit.t2(), EPS, label);
            assertEquals(Math.abs(to - o[0]), hit.t2End(), EPS, label);
        }
    }

    @Test
    void circlesAndLines() {
        var two = GeometryAnalysis.intersect(circle(0, 5), circle(6, 5));
        assertEquals(2, two.size());
        for (var hit : two) {
            assertEquals(3, hit.start().x(), EPS);
            assertEquals(4, Math.abs(hit.start().y()), EPS);
        }
        // through the seam of the circle at (5, 0, 0)
        var seam = GeometryAnalysis.intersect(circle(0, 5), trimmedLine(5, 0, 0, 0, 1, 0));
        assertEquals(1, seam.size(), seam.toString());
        var diameter = GeometryAnalysis.intersect(circle(0, 5), trimmedLine(0, 0, 0, 1, 0, 0));
        assertEquals(2, diameter.size(), diameter.toString());
    }

    private static Geom_TrimmedCurve trimmedLine(double x, double y, double z, double dx, double dy, double dz) {
        return new Geom_TrimmedCurve(line(x, y, z, dx, dy, dz), -20, 20);
    }

    @Test
    void tangencies() {
        double r = Math.sqrt(0.5);
        for (Geom_TrimmedCurve tangent : List.of(trimmedLine(5, 0, 0, 0, 1, 0), trimmedLine(0, 5, 0, 1, 0, 0),
                trimmedLine(5 * r, 5 * r, 0, -1, 1, 0))) {
            assertEquals(1, GeometryAnalysis.intersect(circle(0, 5), tangent).size());
        }
        for (Geom_Circle other : List.of(circle(10, 5), circle(2, 3))) {
            var hits = GeometryAnalysis.intersect(circle(0, 5), other);
            assertEquals(1, hits.size(), hits.toString());
            assertEquals(5, hits.getFirst().start().x(), EPS);
        }
    }

    @Test
    void partlyCoincidingSplines() {
        Geom_Curve parabola = Geometry.bsplineCurve(new double[]{0, 0, 0, 5, 10, 0, 10, 0, 0}, null,
                new double[]{0, 0, 0, 1, 1, 1}, 2);
        var hits = GeometryAnalysis.intersect(new BRepBuilderAPI_MakeEdge(parabola).edge(),
                new BRepBuilderAPI_MakeEdge(parabola, 0.2, 0.8).edge(), GeometryAnalysis.DEFAULT_TOLERANCE);
        assertEquals(1, hits.size(), hits.toString());
        var hit = hits.getFirst();
        assertTrue(hit.segment());
        assertEquals(0.2, hit.t1(), 1e-4);
        assertEquals(0.8, hit.t1End(), 1e-4);
        assertEquals(0.2, hit.t2(), 1e-4);
        assertEquals(0.8, hit.t2End(), 1e-4);
    }

    @Test
    void identicalCircles() {
        var hits = GeometryAnalysis.intersect(circle(0, 5), circle(0, 5));
        assertEquals(1, hits.size(), hits.toString());
        assertTrue(hits.getFirst().segment());
        assertEquals(2 * Math.PI, hits.getFirst().t1End() - hits.getFirst().t1(), EPS);
    }

    @Test
    void unboundedGeometryIsRejected() {
        Geom_Line x = line(0, 0, 0, 1, 0, 0);
        Geom_Plane plane = new Geom_Plane(new gp_Pnt(0, 0, 1), new gp_Dir(0, 0, 1));
        assertThrows(OcctException.class, () -> GeometryAnalysis.intersect(x, circle(0, 5)));
        assertThrows(OcctException.class, () -> GeometryAnalysis.distance(x, x));
        assertThrows(OcctException.class, () -> GeometryAnalysis.distance(circle(0, 5), plane));
    }

    @Test
    void shapeDistanceOfVerticesAndEdges() {
        try (var vertex = new de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeVertex(new gp_Pnt(3, 4, 0));
             var other = new de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeVertex(new gp_Pnt(0, 0, 0))) {
            var d = GeometryAnalysis.shapeDistance(vertex.vertex(), other.vertex());
            assertEquals(5, d.distance(), EPS);
            assertPoint(3, 4, 0, d.point1());
            assertPoint(0, 0, 0, d.point2());
        }
    }

    @Test
    void curveDistance() {
        var skew = GeometryAnalysis.distance(segment(0, 0, 0, 10, 0, 0), segment(3, -5, 2, 3, 5, 2));
        assertEquals(2, skew.distance(), EPS);
        assertPoint(3, 0, 0, skew.point1());
        assertPoint(3, 0, 2, skew.point2());
        assertEquals(3, skew.t1(), EPS);
        assertEquals(5, skew.t2(), EPS);
        // closest points are end points
        var ends = GeometryAnalysis.distance(segment(0, 0, 0, 1, 0, 0), segment(4, 4, 0, 9, 4, 0));
        assertEquals(5, ends.distance(), EPS);
        assertEquals(1, ends.t1(), EPS);
        assertEquals(0, ends.t2(), EPS);
        assertEquals(2, GeometryAnalysis.distance(circle(0, 3), circle(0, 5)).distance(), EPS);
    }

    @Test
    void curveSurfaceDistance() {
        var above = GeometryAnalysis.distance(segment(2, 3, 4, 2, 3, 9), square());
        assertEquals(4, above.distance(), EPS);
        assertPoint(2, 3, 4, above.pointOnCurve());
        assertPoint(2, 3, 0, above.pointOnSurface());
        assertEquals(0, above.t(), EPS);
        assertEquals(2, above.u(), EPS);
        assertEquals(3, above.v(), EPS);
        // closest to the boundary of the face
        var beside = GeometryAnalysis.distance(segment(13, 5, 4, 13, 5, 9), square());
        assertEquals(5, beside.distance(), EPS);
        assertPoint(10, 5, 0, beside.pointOnSurface());
        assertEquals(10, beside.u(), EPS);
        assertEquals(5, beside.v(), EPS);
        Geom_SphericalSurface sphere = new Geom_SphericalSurface(
                new gp_Ax3(new gp_Pnt(0, 0, 0), new gp_Dir(0, 0, 1)), 5);
        assertEquals(3, GeometryAnalysis.distance(circle(0, 8), sphere).distance(), EPS);
    }

    @Test
    void curveSurfaceIntersection() {
        var hits = GeometryAnalysis.intersect(segment(2, 3, -4, 2, 3, 6), square(), EPS);
        assertEquals(1, hits.size());
        assertPoint(2, 3, 0, hits.getFirst().start());
        assertEquals(4, hits.getFirst().t(), EPS);
        assertEquals(2, hits.getFirst().u(), EPS);
        assertEquals(3, hits.getFirst().v(), EPS);
        // outside the trimmed face
        assertTrue(GeometryAnalysis.intersect(segment(20, 3, -4, 20, 3, 6), square(), EPS).isEmpty());
        // lying in the face
        var in = GeometryAnalysis.intersect(segment(-5, 5, 0, 15, 5, 0), square(), EPS);
        assertEquals(1, in.size(), in.toString());
        assertTrue(in.getFirst().segment());
        assertPoint(0, 5, 0, in.getFirst().start());
        assertPoint(10, 5, 0, in.getFirst().end());
        // only touching a corner of the face, in its plane
        var corner = GeometryAnalysis.intersect(segment(-5, 5, 0, 5, -5, 0), square(), EPS);
        assertEquals(1, corner.size(), corner.toString());
        assertPoint(0, 0, 0, corner.getFirst().start());
        Geom_SphericalSurface sphere = new Geom_SphericalSurface(
                new gp_Ax3(new gp_Pnt(0, 0, 0), new gp_Dir(0, 0, 1)), 5);
        assertEquals(2, GeometryAnalysis.intersect(trimmedLine(0, 1, 1, 1, 0, 0), sphere).size());
        assertEquals(1, GeometryAnalysis.intersect(trimmedLine(0, 0, 5, 1, 0, 0), sphere).size());
    }

    @Test
    void projectOntoCurves() {
        TopoDS_Wire wire = Geometry.connectEdges(List.of(segment(0, 0, 0, 10, 0, 0), segment(10, 0, 0, 10, 10, 0)), EPS);
        var inside = GeometryAnalysis.projectOnCurve(new gp_Pnt(4, 3, 0), wire);
        assertEquals(3, inside.distance(), EPS);
        assertPoint(4, 0, 0, inside.point());
        assertEquals(4, inside.t(), EPS);
        assertFalse(inside.atEnd());
        // the joint of the two edges is not an end
        var joint = GeometryAnalysis.projectOnCurve(new gp_Pnt(13, -4, 0), wire);
        assertEquals(5, joint.distance(), EPS);
        assertFalse(joint.atEnd());
        var end = GeometryAnalysis.projectOnCurve(new gp_Pnt(-3, 4, 0), wire);
        assertEquals(5, end.distance(), EPS);
        assertTrue(end.atEnd());
    }

    @Test
    void projectOntoSurfaces() {
        var inside = GeometryAnalysis.projectOnSurface(new gp_Pnt(2, 3, 4), square());
        assertEquals(4, inside.distance(), EPS);
        assertEquals(2, inside.u(), EPS);
        assertEquals(3, inside.v(), EPS);
        assertFalse(inside.onBoundary());
        var beyond = GeometryAnalysis.projectOnSurface(new gp_Pnt(13, 5, 4), square());
        assertEquals(5, beyond.distance(), EPS);
        assertPoint(10, 5, 0, beyond.point());
        assertTrue(beyond.onBoundary());
        // the seam of a sphere is not a border
        Geom_SphericalSurface sphere = new Geom_SphericalSurface(
                new gp_Ax3(new gp_Pnt(0, 0, 0), new gp_Dir(0, 0, 1)), 5);
        var onSeam = GeometryAnalysis.projectOnSurface(new gp_Pnt(8, 0, 0), sphere);
        assertEquals(3, onSeam.distance(), EPS);
        assertFalse(onSeam.onBoundary());
    }

    @Test
    void edgesBetweenSewnPatchesAreNotBoundary() {
        gp_Pln xy = new gp_Pln(new gp_Pnt(0, 0, 0), new gp_Dir(0, 0, 1));
        TopoDS_Shape shell = Geometry.sew(List.of(square(),
                new BRepBuilderAPI_MakeFace(xy, 10, 20, 0, 10).face()), 1e-6);
        var joint = GeometryAnalysis.projectOnSurface(new gp_Pnt(10, 5, 2), shell);
        assertEquals(2, joint.distance(), EPS);
        assertFalse(joint.onBoundary());
        var second = GeometryAnalysis.projectOnSurface(new gp_Pnt(15, 5, 2), shell);
        assertEquals(15, second.u(), EPS);
        var deviation = GeometryAnalysis.maxDeviationFromSurface(segment(1, 5, 0, 19, 5, 0), shell);
        assertEquals(0, deviation.distance(), EPS);
    }

    @Test
    void deviationFromSurface() {
        // the cases which intersect and distance cannot judge
        var above = GeometryAnalysis.maxDeviationFromSurface(segment(1, 1, 0.5, 9, 1, 0.5), square());
        assertEquals(0.5, above.distance(), EPS);
        var leaving = GeometryAnalysis.maxDeviationFromSurface(segment(1, 1, 0, 9, 1, 3), square());
        assertEquals(3, leaving.distance(), EPS);
        assertPoint(9, 1, 3, leaving.point());
        assertFalse(leaving.target().onBoundary());
        // too small surface: the worst point is beyond its border
        var beyond = GeometryAnalysis.maxDeviationFromSurface(segment(5, 5, 0, 14, 5, 0), square());
        assertEquals(4, beyond.distance(), EPS);
        assertTrue(beyond.target().onBoundary());
        // maximum between samples: a parabola, highest (z = 1) in the middle
        Geom_Curve arc = Geometry.bsplineCurve(new double[]{0, 5, 0, 5, 5, 2, 10, 5, 0}, null,
                new double[]{0, 0, 0, 1, 1, 1}, 2);
        var peak = GeometryAnalysis.maxDeviationFromSurface(new BRepBuilderAPI_MakeEdge(arc).edge(), square(), 4);
        assertEquals(1, peak.distance(), EPS);
        assertEquals(0.5, peak.t(), 1e-3);
    }

    @Test
    void deviationFromCurves() {
        TopoDS_Edge longer = segment(0, 0, 0, 10, 0, 0);
        TopoDS_Edge shorter = segment(2, 1, 0, 8, 1, 0);
        var inner = GeometryAnalysis.maxDeviationFromCurves(shorter, longer);
        assertEquals(1, inner.distance(), EPS);
        var outer = GeometryAnalysis.maxDeviationFromCurves(longer, shorter);
        assertEquals(Math.sqrt(5), outer.distance(), EPS);
        assertTrue(outer.target().atEnd());
        // all edges of a wire are checked
        TopoDS_Wire wire = Geometry.connectEdges(List.of(longer, segment(10, 0, 0, 10, 7, 0)), EPS);
        assertEquals(7, GeometryAnalysis.maxDeviationFromCurves(wire, longer).distance(), EPS);
    }

    @Test
    void wrongTargetsAreRejected() {
        TopoDS_Edge edge = segment(0, 0, 0, 1, 0, 0);
        gp_Pnt p = new gp_Pnt(0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> GeometryAnalysis.projectOnSurface(p, edge));
        assertThrows(IllegalArgumentException.class, () -> GeometryAnalysis.projectOnCurve(p, square()));
        Geom_Plane plane = new Geom_Plane(new gp_Pnt(0, 0, 1), new gp_Dir(0, 0, 1));
        assertThrows(OcctException.class, () -> GeometryAnalysis.projectOnSurface(p, plane));
    }
}
