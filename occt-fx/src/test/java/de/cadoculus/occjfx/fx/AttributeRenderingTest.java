package de.cadoculus.occjfx.fx;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeWire;
import de.cadoculus.occjfx.occt.brepgprop.BRepGProp;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeBox;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.gprop.GProp_GProps;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/**
 * User attributes and custom shaders: faces and edges carry records, the sample shader colors
 * them by an attribute, picking reports object, face / edge index and record. Needs X11.
 */
class AttributeRenderingTest {

    static final int W = 400, H = 300;

    static int[] rgb(MemorySegment pixels, int x, int y) {
        int argb = pixels.getAtIndex(JAVA_INT, (long) y * W + x);
        return new int[]{(argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF};
    }

    static int countReddish(MemorySegment pixels) {
        int n = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int[] c = rgb(pixels, x, y);
                if (c[0] > 150 && c[1] < 90 && c[2] < 90) {
                    n++;
                }
            }
        }
        return n;
    }

    static double centroidZ(TopoDS_Shape face) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.surfaceProperties(face, p);
            return p.centreOfMass().z();
        }
    }

    @Test
    void facesAndWiresCarryAttributesForShadersAndPicking() throws Exception {
        Assumptions.assumeTrue(System.getenv("DISPLAY") != null, "no X11 display");
        AttributeSchema schema = AttributeSchema.of("quality", "level");
        AttributeTable table = new AttributeTable(schema);
        int low = table.add(0, 1);   // quality 0 -> blue
        int high = table.add(1, 2);  // quality 1 -> red
        assertEquals("#1 {quality=1, level=2}", table.describe(high));

        try (OcctViewer viewer = new OcctViewer(W, H); Arena arena = Arena.ofConfined()) {
            MemorySegment pixels = arena.allocate((long) W * H * 4);
            viewer.setAntialiasing(0);
            viewer.setAxesVisible(false); // its red X arrow would count as red pixels

            // reference: OpenCascade's own program
            TopoDS_Shape box = new BRepPrimAPI_MakeBox(new gp_Pnt(0, 0, 0), 100, 100, 10).shape();
            viewer.display(box, 0.2, 0.6, 0.3, 0, OcctViewer.DisplayMode.SHADED);
            viewer.setView(OcctViewer.ViewOrientation.ISO);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-reference.png"));
            int[][] referenceImage = new int[H][];
            for (int y = 0; y < H; y++) {
                referenceImage[y] = new int[W];
                for (int x = 0; x < W; x++) {
                    referenceImage[y][x] = pixels.getAtIndex(JAVA_INT, (long) y * W + x);
                }
            }
            viewer.clear();

            // attributed box with the sample shader in object color mode: looks the same
            viewer.setAttributeTable(table);
            viewer.setShaders(OcctShaders.sample(schema));
            int id = viewer.displayAttributed(box, 0.2, 0.6, 0.3, 0, OcctViewer.DisplayMode.SHADED, low);
            int nbFaces = viewer.subShapeCount(id, Pick.SubShapeType.FACE);
            assertEquals(6, nbFaces);
            assertEquals(12, viewer.subShapeCount(id, Pick.SubShapeType.EDGE));
            int[] faceRecords = new int[nbFaces];
            int top = -1;
            for (int i = 0; i < nbFaces; i++) {
                boolean isTop = centroidZ(viewer.subShape(id, Pick.SubShapeType.FACE, i)) > 9.9;
                faceRecords[i] = isTop ? high : -1;
                top = isTop ? i : top;
            }
            viewer.setSubShapeRecords(id, Pick.SubShapeType.FACE, faceRecords);
            viewer.setView(OcctViewer.ViewOrientation.ISO);
            OcctShaders.colorByObject(viewer);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-object-color.png"));
            // same image as OpenCascade's own program (small differences: rounding, edge pixels)
            int differing = 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    int a = referenceImage[y][x], b = pixels.getAtIndex(JAVA_INT, (long) y * W + x);
                    for (int shift = 0; shift < 24; shift += 8) {
                        if (Math.abs(((a >> shift) & 0xFF) - ((b >> shift) & 0xFF)) > 3) {
                            differing++;
                            break;
                        }
                    }
                }
            }
            assertTrue(differing < W * H / 200, "sample shader reproduces OpenCascade's look: " + differing
                    + " pixels differ");

            // a pixel of the top face, found by picking
            viewer.setSelectionMode(OcctViewer.SelectionMode.FACE);
            int px = -1, py = -1;
            for (int y = 10; y < H - 10 && px < 0; y += 4) {
                viewer.mouseMove(W / 2, y, 0, 0);
                assertTrue(viewer.render(pixels, W * 4));
                Pick p = viewer.detected();
                if (p != null && p.subShapeIndex() == top) {
                    px = W / 2;
                    py = y + 8; // a bit inside the face
                }
            }
            assertTrue(px >= 0, "top face found by picking");
            viewer.mouseMove(5, 5, 0, 0); // nothing highlighted

            // color by attribute: the top face (record "high") is red
            OcctShaders.colorByAttribute(viewer, schema, "quality", 0, 1);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-by-quality.png"));
            int[] red = rgb(pixels, px, py);
            assertTrue(red[0] > red[1] + 60 && red[0] > red[2] + 60, "top face red: " + java.util.Arrays.toString(red));

            // values change on the GPU without rebuilding: quality of "high" -> 0 = blue
            table.set(high, "quality", 0);
            viewer.setAttributeTable(table);
            assertTrue(viewer.render(pixels, W * 4));
            int[] blue = rgb(pixels, px, py);
            assertTrue(blue[2] > blue[0] + 60 && blue[2] > blue[1] + 30, "top face blue after update: " + java.util.Arrays.toString(blue));
            table.set(high, "quality", 1);
            viewer.setAttributeTable(table);

            // picking: face index and record of the face under the mouse
            viewer.mouseMove(px, py, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            Pick hover = viewer.detected();
            assertNotNull(hover, "face under the mouse");
            assertEquals(new Pick(id, Pick.SubShapeType.FACE, top, high), hover);
            viewer.mouseButtons(px, py, OcctViewer.MOUSE_LEFT, 0);
            viewer.mouseButtons(px, py, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            assertEquals(hover, viewer.selected(0));

            // whole objects: record of the object
            viewer.clearSelection();
            viewer.setSelectionMode(OcctViewer.SelectionMode.OBJECT);
            viewer.mouseMove(px + 1, py, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            assertEquals(new Pick(id, Pick.SubShapeType.NONE, -1, low), viewer.detected());
            // highlighted like OpenCascade's AIS_Shape: the outline in the highlight color (drawn by
            // the line shader, which then ignores the attribute color), the faces unchanged
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-highlighted.png"));
            assertArrayEquals(red, rgb(pixels, px, py), "faces keep their color while hovered");
            int cyan = 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    int[] c = rgb(pixels, x, y);
                    cyan += c[0] < 80 && c[1] > 180 && c[2] > 180 ? 1 : 0;
                }
            }
            assertTrue(cyan > 100, "highlighted outline: " + cyan + " cyan pixels");

            // a wire: edges carry records as well
            viewer.clear();
            TopoDS_Wire wire = new BRepBuilderAPI_MakeWire(
                    new BRepBuilderAPI_MakeEdge(new gp_Pnt(0, 0, 0), new gp_Pnt(100, 0, 0)).edge(),
                    new BRepBuilderAPI_MakeEdge(new gp_Pnt(100, 0, 0), new gp_Pnt(100, 60, 0)).edge(),
                    new BRepBuilderAPI_MakeEdge(new gp_Pnt(100, 60, 0), new gp_Pnt(0, 60, 0)).edge()).wire();
            int wireId = viewer.displayAttributed(wire, 0.1, 0.8, 0.1, 0, OcctViewer.DisplayMode.SHADED, low);
            assertEquals(3, viewer.subShapeCount(wireId, Pick.SubShapeType.EDGE));
            viewer.setSubShapeRecords(wireId, Pick.SubShapeType.EDGE, new int[]{high, low, high});
            viewer.setView(OcctViewer.ViewOrientation.TOP);
            OcctShaders.colorByObject(viewer);
            assertTrue(viewer.render(pixels, W * 4));
            assertEquals(0, countReddish(pixels), "object color: green wire");
            OcctShaders.colorByAttribute(viewer, schema, "quality", 0, 1);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-wire.png"));
            assertTrue(countReddish(pixels) > 50, "red edges of the wire: " + countReddish(pixels));
        }
    }

    /** Index of the face of an attributed object whose centroid is highest (the top face of a box). */
    static int topFace(OcctViewer viewer, int id) {
        int top = -1;
        double best = -1e300;
        for (int i = 0; i < viewer.subShapeCount(id, Pick.SubShapeType.FACE); i++) {
            double z = centroidZ(viewer.subShape(id, Pick.SubShapeType.FACE, i));
            if (z > best) {
                best = z;
                top = i;
            }
        }
        return top;
    }

    @Test
    void syncAndShaderHighlight() throws Exception {
        Assumptions.assumeTrue(System.getenv("DISPLAY") != null, "no X11 display");
        AttributeSchema schema = AttributeSchema.of("quality");
        AttributeTable table = new AttributeTable(schema);
        int low = table.add(0);
        int high = table.add(1);
        try (OcctViewer viewer = new OcctViewer(W, H); Arena arena = Arena.ofConfined()) {
            MemorySegment pixels = arena.allocate((long) W * H * 4);
            viewer.setAntialiasing(0);
            viewer.setAxesVisible(false);
            viewer.setAttributeTable(table);
            viewer.setShaders(OcctShaders.sample(schema));
            TopoDS_Shape box = new BRepPrimAPI_MakeBox(new gp_Pnt(0, 0, 0), 100, 100, 10).shape();
            int id = viewer.displayAttributed(box, 0.2, 0.6, 0.3, 0, OcctViewer.DisplayMode.SHADED, low);
            viewer.setView(OcctViewer.ViewOrientation.ISO);
            viewer.fitAll();
            OcctShaders.colorByAttribute(viewer, schema, "quality", 0, 1);
            int top = topFace(viewer, id);
            // the top face is in the middle of the upper half in the iso view
            int px = W / 2, py = H / 2 - 20;
            assertTrue(viewer.render(pixels, W * 4));
            int[] blue = rgb(pixels, px, py);
            assertTrue(blue[2] > blue[0] + 60, "record low: blue " + java.util.Arrays.toString(blue));

            // reassigning records: no rebuild, visible with the next frame
            int[] records = new int[viewer.subShapeCount(id, Pick.SubShapeType.FACE)];
            java.util.Arrays.fill(records, -1);
            records[top] = high;
            viewer.setSubShapeRecords(id, Pick.SubShapeType.FACE, records);
            assertTrue(viewer.render(pixels, W * 4));
            int[] red = rgb(pixels, px, py);
            assertTrue(red[0] > red[2] + 60, "record high: red " + java.util.Arrays.toString(red));

            // changing values: sync uploads only if the table changed
            assertFalse(viewer.syncAttributes(), "nothing changed yet");
            table.set(high, "quality", 0);
            assertTrue(viewer.syncAttributes());
            assertTrue(viewer.render(pixels, W * 4));
            assertArrayEquals(blue, rgb(pixels, px, py), "value change shown");
            table.set(high, "quality", 1);
            viewer.syncAttributes();

            // highlighting drawn by the shader: the attribute color (red) stays, a glow in the
            // highlight color is added
            viewer.setSelectionMode(OcctViewer.SelectionMode.FACE);
            viewer.setShaderHighlight(new HighlightStyle(1, 0, 1, 1, 0), new HighlightStyle(0, 1, 1, 1, 0));
            viewer.mouseMove(px, py, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            assertEquals(new Pick(id, Pick.SubShapeType.FACE, top, high), viewer.detected());
            int[] hovered = rgb(pixels, px, py);
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-shader-hover.png"));
            assertTrue(hovered[1] > red[1] + 40 && hovered[2] > red[2] + 40 && hovered[0] >= red[0] - 5,
                    "hovered: red " + java.util.Arrays.toString(red) + " + cyan glow, got "
                            + java.util.Arrays.toString(hovered));
            viewer.mouseButtons(px, py, OcctViewer.MOUSE_LEFT, 0);
            viewer.mouseButtons(px, py, 0, 0);
            viewer.mouseMove(5, 5, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            assertEquals(1, viewer.selectionCount());
            int[] magenta = rgb(pixels, px, py);
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-shader-selected.png"));
            assertTrue(magenta[2] > red[2] + 40 && magenta[0] >= red[0] - 5 && Math.abs(magenta[1] - red[1]) < 15,
                    "selected: red " + java.util.Arrays.toString(red) + " + magenta glow, got "
                            + java.util.Arrays.toString(magenta));
            // other faces unchanged (a pixel of the front side strip)
            int[] side = rgb(pixels, W / 2, 258);
            assertTrue(side[2] > side[0] + 60, "side face blue: " + java.util.Arrays.toString(side));

            // transparent selection: the background shows through the top face (and the box's
            // bottom face behind it)
            viewer.setShaderHighlight(new HighlightStyle(1, 0, 1, 0, 0.8), null);
            viewer.mouseMove(px, py, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            viewer.mouseButtons(px, py, OcctViewer.MOUSE_LEFT, 0);
            viewer.mouseButtons(px, py, 0, 0);
            viewer.mouseMove(5, 5, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/attr-shader-transparent.png"));
            int[] seeThrough = rgb(pixels, px, py);
            assertFalse(java.util.Arrays.equals(seeThrough, red), "transparent: " + java.util.Arrays.toString(seeThrough)
                    + " vs opaque " + java.util.Arrays.toString(red));
            assertArrayEquals(side, rgb(pixels, W / 2, 258), "unselected faces stay opaque");

            // deselect: back to the attribute color
            viewer.clearSelection();
            assertTrue(viewer.render(pixels, W * 4));
            assertArrayEquals(red, rgb(pixels, px, py), "deselected");

            // OpenCascade's highlighting again
            viewer.setShaderHighlight(null, null);
            assertTrue(viewer.render(pixels, W * 4));
            assertArrayEquals(red, rgb(pixels, px, py));
        }
    }
}
