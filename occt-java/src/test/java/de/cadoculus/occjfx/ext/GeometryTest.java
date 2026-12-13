package de.cadoculus.occjfx.ext;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.occt.OcctLibrary;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeWire;
import de.cadoculus.occjfx.occt.brepgprop.BRepGProp;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_Surface;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.gprop.GProp_GProps;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;
import de.cadoculus.occjfx.runtime.OcctException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GeometryTest {

    @BeforeAll
    static void verifyBinding() {
        OcctLibrary.verify();
    }

    /** Bilinear patch 10 x 20 in the plane z = 0, degree 1 in both directions. */
    private static Geom_Surface flatPatch() {
        double[] poles = {
                0, 0, 0, 0, 20, 0,      // u = 0
                10, 0, 0, 10, 20, 0};   // u = 1
        return Geometry.bsplineSurface(2, 2, poles, null, new double[]{0, 0, 1, 1}, new double[]{0, 0, 1, 1}, 1, 1);
    }

    private static double area(TopoDS_Shape s) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.surfaceProperties(s, p);
            return p.mass();
        }
    }

    @Test
    void bsplineCurveFromFlatKnots() {
        // quadratic rational curve = quarter circle of radius 5
        double w = Math.sqrt(0.5);
        Geom_Curve c = Geometry.bsplineCurve(new double[]{5, 0, 0, 5, 5, 0, 0, 5, 0}, new double[]{1, w, 1},
                new double[]{0, 0, 0, 1, 1, 1}, 2);
        assertNotNull(c);
        assertEquals(0, c.firstParameter(), 1e-12);
        assertEquals(1, c.lastParameter(), 1e-12);
        gp_Pnt mid = c.value(0.5);
        assertEquals(5, Math.hypot(mid.x(), mid.y()), 1e-9, "point on the circle");
    }

    @Test
    void untrimmedAndTrimmedFace() {
        Geom_Surface s = flatPatch();
        TopoDS_Shape full = Geometry.boundedFace(s, null, 1e-6);
        assertEquals(TopAbs_ShapeEnum.TopAbs_FACE, full.shapeType());
        assertEquals(200, area(full), 1e-6);

        // boundary given in 3D only: the triangle (0,0) (10,0) (0,20)
        TopoDS_Wire wire;
        try (BRepBuilderAPI_MakeWire mw = new BRepBuilderAPI_MakeWire()) {
            mw.add(new BRepBuilderAPI_MakeEdge(new gp_Pnt(0, 0, 0), new gp_Pnt(10, 0, 0)).edge());
            mw.add(new BRepBuilderAPI_MakeEdge(new gp_Pnt(10, 0, 0), new gp_Pnt(0, 20, 0)).edge());
            mw.add(new BRepBuilderAPI_MakeEdge(new gp_Pnt(0, 20, 0), new gp_Pnt(0, 0, 0)).edge());
            wire = mw.wire();
        }
        TopoDS_Shape trimmed = Geometry.boundedFace(s, wire, 1e-6);
        assertEquals(TopAbs_ShapeEnum.TopAbs_FACE, trimmed.shapeType());
        assertEquals(100, area(trimmed), 1e-6);
    }

    @Test
    void connectUnorderedEdgesWithGaps() {
        // triangle, edges shuffled and reversed, 1e-4 gaps between them
        var e1 = new BRepBuilderAPI_MakeEdge(new gp_Pnt(10, 0, 0), new gp_Pnt(0, 0, 0)).edge();
        var e2 = new BRepBuilderAPI_MakeEdge(new gp_Pnt(0, 20.0001, 0), new gp_Pnt(0, 0.0001, 0)).edge();
        var e3 = new BRepBuilderAPI_MakeEdge(new gp_Pnt(10.0001, 0, 0), new gp_Pnt(0, 20, 0)).edge();
        TopoDS_Wire wire = Geometry.connectEdges(List.of(e1, e2, e3), 1e-3);
        assertNotNull(wire);
        TopoDS_Shape face = Geometry.boundedFace(flatPatch(), wire, 1e-3);
        assertEquals(100, area(face), 1e-2);
    }

    @Test
    void sewTwoPatches() {
        TopoDS_Shape a = Geometry.boundedFace(flatPatch(), null, 1e-6);
        double[] poles = {10, 0, 0, 10, 20, 0, 20, 0, 5, 20, 20, 5};
        TopoDS_Shape b = Geometry.boundedFace(Geometry.bsplineSurface(2, 2, poles, null,
                new double[]{0, 0, 1, 1}, new double[]{0, 0, 1, 1}, 1, 1), null, 1e-6);
        TopoDS_Shape sewn = Geometry.sew(List.of(a, b), 1e-3);
        assertEquals(TopAbs_ShapeEnum.TopAbs_SHELL, sewn.shapeType());
    }

    @Test
    void invalidKnotVectorIsReported() {
        OcctException ex = assertThrows(OcctException.class, () -> Geometry.bsplineSurface(2, 2,
                new double[12], null, new double[]{0, 1, 1}, new double[]{0, 0, 1, 1}, 1, 1));
        assertTrue(ex.getMessage().contains("knots"), ex.getMessage());
    }
}
