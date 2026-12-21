package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The three boolean cases: hole inside, notch at the border, no overlap with a warning. */
class BooleanExamplesTest {

    @Test
    void cutsHoleNotchAndNothing() {
        List<GeometryExample> examples = BooleanExamples.all();
        GeometryExample inside = examples.get(0), overlapping = examples.get(1), outside = examples.get(2);

        // one face each; the hole adds an inner wire, the notch changes the outer one
        for (GeometryExample ex : examples) {
            assertEquals(1, BooleanExamples.count(ex.shapes.getFirst(), TopAbs_ShapeEnum.TopAbs_FACE), ex.name);
        }
        assertEquals(2, BooleanExamples.count(inside.shapes.getFirst(), TopAbs_ShapeEnum.TopAbs_WIRE));
        assertEquals(1, BooleanExamples.count(overlapping.shapes.getFirst(), TopAbs_ShapeEnum.TopAbs_WIRE));
        assertEquals(6, BooleanExamples.count(overlapping.shapes.getFirst(), TopAbs_ShapeEnum.TopAbs_EDGE),
                "4 border edges, 2 of them shortened, plus 2 edges of the notch");
        assertEquals(4, BooleanExamples.count(outside.shapes.getFirst(), TopAbs_ShapeEnum.TopAbs_EDGE));

        // base contour + hole contour where the tool overlaps, a warning where it does not
        assertNull(inside.warning);
        assertNull(overlapping.warning);
        assertEquals(2, inside.contours.size());
        assertEquals(2, overlapping.contours.size());
        assertEquals(1, outside.contours.size());
        assertNotNull(outside.warning);
    }
}
