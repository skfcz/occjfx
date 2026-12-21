package de.cadoculus.occjfx.fx;

import de.cadoculus.occjfx.occt.ais.AIS_InteractiveObject;
import de.cadoculus.occjfx.occt.ais.AIS_Shape;
import de.cadoculus.occjfx.occt.ais.AIS_TextLabel;
import de.cadoculus.occjfx.occt.ais.AIS_Trihedron;
import de.cadoculus.occjfx.occt.aspect.Aspect_TypeOfLine;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.geom.Geom_Axis2Placement;
import de.cadoculus.occjfx.occt.gp.gp;
import de.cadoculus.occjfx.occt.gp.gp_Pln;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.graphic3d.Graphic3d_HorizontalTextAlignment;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_LineAspect;
import de.cadoculus.occjfx.occt.prsdim.PrsDim_LengthDimension;
import de.cadoculus.occjfx.occt.quantity.Quantity_Color;
import de.cadoculus.occjfx.occt.quantity.Quantity_TypeOfColor;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The hybrid API: visualization objects created and styled through the generated binding,
 * displayed, changed and removed through the viewer. Needs an X11 display.
 */
class HybridBindingTest {

    static final int W = 400, H = 300;

    static int changedPixels(MemorySegment a, MemorySegment b) {
        int n = 0;
        for (long i = 0; i < (long) W * H; i++) {
            if (a.getAtIndex(JAVA_INT, i) != b.getAtIndex(JAVA_INT, i)) {
                n++;
            }
        }
        return n;
    }

    static Quantity_Color rgb(double r, double g, double b) {
        return new Quantity_Color(r, g, b, Quantity_TypeOfColor.Quantity_TOC_RGB);
    }

    @Test
    void textLabelRoundTripsUnicode() {
        AIS_TextLabel label = new AIS_TextLabel();
        label.setText("Länge Ø 12 µm");
        assertEquals("Länge Ø 12 µm", label.text(), "TCollection_ExtendedString <-> UTF-8");
    }

    @Test
    void displaysChangesAndRemovesBindingObjects() throws Exception {
        Assumptions.assumeTrue(System.getenv("DISPLAY") != null, "no X11 display");
        try (OcctViewer viewer = new OcctViewer(W, H); Arena arena = Arena.ofConfined()) {
            viewer.setAntialiasing(0);
            MemorySegment empty = arena.allocate((long) W * H * 4);
            MemorySegment frame = arena.allocate((long) W * H * 4);
            MemorySegment after = arena.allocate((long) W * H * 4);

            // a shape shown the usual way, to frame the scene
            TopoDS_Shape edge = new BRepBuilderAPI_MakeEdge(new gp_Pnt(0, 0, 0), new gp_Pnt(50, 0, 0)).edge();
            int shapeId = viewer.display(edge, 0.2, 0.2, 0.2, 0, OcctViewer.DisplayMode.WIREFRAME);
            viewer.setView(OcctViewer.ViewOrientation.TOP);
            viewer.fitAll();
            assertTrue(viewer.render(empty, W * 4));

            // dimension, text label and trihedron created through the binding
            PrsDim_LengthDimension dim = new PrsDim_LengthDimension(new gp_Pnt(0, 0, 0), new gp_Pnt(50, 0, 0),
                    new gp_Pln(new gp_Pnt(0, 0, 0), gp.dz()));
            dim.setFlyout(10);
            assertEquals(50, dim.getValue(), 1e-9);
            int dimId = viewer.display(dim, true);

            AIS_TextLabel label = new AIS_TextLabel();
            label.setText("occjfx");
            label.setPosition(new gp_Pnt(25, -10, 0));
            label.setHeight(16);
            label.setHJustification(Graphic3d_HorizontalTextAlignment.Graphic3d_HTA_CENTER);
            label.setColor(rgb(0.8, 0.1, 0.1));
            int labelId = viewer.display(label, false);

            int triId = viewer.display(new AIS_Trihedron(new Geom_Axis2Placement(gp.xoy())), false);
            assertTrue(dimId > 0 && labelId > 0 && triId > 0);
            assertThrows(RuntimeException.class, () -> viewer.display(label, false), "displayed twice");

            assertTrue(viewer.render(frame, W * 4));
            assertTrue(changedPixels(empty, frame) > 200, "the new objects are drawn");
            OcctViewerTest.save(frame, W, H, Path.of("target/render-hybrid.png"));

            // the AIS_Shape behind a displayed shape: thicker, dashed, changed via redisplay
            AIS_InteractiveObject obj = viewer.object(shapeId);
            AIS_Shape shape = AIS_Shape.downcast(obj);
            assertNotNull(shape);
            shape.setWidth(4);
            shape.attributes().setWireAspect(new Prs3d_LineAspect(rgb(0, 0, 1), Aspect_TypeOfLine.Aspect_TOL_DASH, 4));
            assertTrue(viewer.redisplay(shapeId));
            assertEquals(4, shape.width(), 1e-9);
            assertTrue(viewer.render(after, W * 4));
            assertTrue(changedPixels(frame, after) > 50, "the restyled shape looks different");
            OcctViewerTest.save(after, W, H, Path.of("target/render-hybrid-restyled.png"));

            // a label changed after display
            label.setText("changed");
            assertTrue(viewer.redisplay(labelId));
            assertNotNull(AIS_TextLabel.downcast(viewer.object(labelId)));

            assertTrue(viewer.remove(dimId));
            assertTrue(viewer.remove(labelId));
            assertTrue(viewer.remove(triId));
            assertFalse(viewer.remove(labelId));
            assertNull(viewer.object(labelId));
            assertFalse(viewer.redisplay(labelId));
        }
    }
}
