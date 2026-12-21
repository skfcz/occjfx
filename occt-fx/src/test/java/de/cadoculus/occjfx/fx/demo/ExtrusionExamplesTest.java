package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.occt.brep.BRep_Tool;
import de.cadoculus.occjfx.occt.brepoffsetapi.BRepOffsetAPI_MakePipeShell;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topexp.TopExp_Explorer;
import de.cadoculus.occjfx.occt.topods.TopoDS;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The extrusion examples build valid shapes, and the vectors twist the section by 10°. */
class ExtrusionExamplesTest {

    @Test
    void allExtrusionsBuild() {
        for (ExtrusionExamples.Profile profile : ExtrusionExamples.Profile.values()) {
            for (GeometryExample ex : ExtrusionExamples.all(profile)) {
                assertEquals(1, ex.shapes.size(), ex.name);
                assertFalse(ex.shapes.getFirst().isNull(), ex.name + " / " + profile);
            }
        }
    }

    @Test
    void twistVectorsArePerpendicularAndTurnByTheTwist() {
        double[] poles = ExtrusionExamples.spinePoles(0);
        double[][] untwisted = ExtrusionExamples.twistVectors(poles, 0, 1);
        double[][] twisted = ExtrusionExamples.twistVectors(poles, 10, 1);
        int last = twisted.length - 1;
        assertArrayEquals(new double[]{1, 0, 0}, twisted[0], 1e-12);
        assertEquals(10, Math.toDegrees(Math.acos(dot(untwisted[last], twisted[last]))), 1e-9);
    }

    /** The end of the L leg along +X turns by 10° against the same sweep without twist. */
    @Test
    void sectionIsTwistedBy10DegreesAtTheEnd() {
        double[] untwisted = endLegDirection(0);
        double[] twisted = endLegDirection(10);
        double angle = Math.toDegrees(Math.acos(dot(untwisted, twisted)));
        assertEquals(10, angle, 0.5, "twist at the end of the path");
    }

    private static double[] endLegDirection(double twistDegrees) {
        double[] poles = ExtrusionExamples.spinePoles(0);
        ExtrusionExamples.Section section = ExtrusionExamples.section(ExtrusionExamples.Profile.L_SHAPE, 0);
        BRepOffsetAPI_MakePipeShell pipe = ExtrusionExamples.twistedPipe(section, poles,
                ExtrusionExamples.twistVectors(poles, twistDegrees, ExtrusionExamples.VECTOR_LENGTH));
        assertTrue(pipe.isDone());
        List<gp_Pnt> vertices = vertices(pipe.lastShape());
        assertEquals(3, vertices.size());
        // the L legs are 13 (corner - top) and 14 (corner - right) long
        for (gp_Pnt corner : vertices) {
            for (gp_Pnt right : vertices) {
                if (Math.abs(corner.distance(right) - 14) < 1e-3) {
                    for (gp_Pnt top : vertices) {
                        if (Math.abs(corner.distance(top) - 13) < 1e-3) {
                            double d = corner.distance(right);
                            return new double[]{(right.x() - corner.x()) / d, (right.y() - corner.y()) / d,
                                    (right.z() - corner.z()) / d};
                        }
                    }
                }
            }
        }
        throw new AssertionError("L legs not found at the end of the sweep");
    }

    /** The distinct vertices of a shape. */
    private static List<gp_Pnt> vertices(TopoDS_Shape shape) {
        List<gp_Pnt> result = new ArrayList<>();
        for (TopExp_Explorer ex = new TopExp_Explorer(shape, TopAbs_ShapeEnum.TopAbs_VERTEX); ex.more(); ex.next()) {
            gp_Pnt p = BRep_Tool.pnt(TopoDS.vertex(ex.current()));
            if (result.stream().noneMatch(q -> q.distance(p) < 1e-6)) {
                result.add(p);
            }
        }
        return result;
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
