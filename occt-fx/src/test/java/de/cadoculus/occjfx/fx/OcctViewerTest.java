package de.cadoculus.occjfx.fx;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.fx.demo.DemoShapes;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/** Renders OCCT scenes offscreen (no JavaFX) and checks the pixels. Needs an X11 display. */
class OcctViewerTest {

    static void save(MemorySegment pixels, int w, int h, Path file) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, pixels.getAtIndex(JAVA_INT, (long) y * w + x)); // BGRA bytes = little endian ARGB int
            }
        }
        Files.createDirectories(file.getParent());
        ImageIO.write(img, "png", file.toFile());
    }

    @Test
    void rendersBottleIntoMemory() throws Exception {
        Assumptions.assumeTrue(System.getenv("DISPLAY") != null, "no X11 display");
        int w = 640, h = 480;
        try (OcctViewer viewer = new OcctViewer(w, h); Arena arena = Arena.ofConfined()) {
            TopoDS_Shape bottle = DemoShapes.bottle(50, 70, 30);
            int id = viewer.display(bottle, 0.3, 0.5, 0.75, 0, OcctViewer.DisplayMode.SHADED);
            assertTrue(id > 0);
            viewer.fitAll();
            MemorySegment pixels = arena.allocate((long) w * h * 4);
            assertTrue(viewer.render(pixels, w * 4));
            System.out.println(viewer.glInfo());

            Set<Integer> colors = new HashSet<>();
            for (long i = 0; i < (long) w * h; i += 97) {
                int argb = pixels.getAtIndex(JAVA_INT, i);
                assertEquals(0xFF, argb >>> 24, "opaque");
                colors.add(argb);
            }
            assertTrue(colors.size() > 50, "a shaded model gives many colors, got " + colors.size());
            // the bottle is in the middle of the view: the center pixel is not background
            int center = pixels.getAtIndex(JAVA_INT, (long) (h / 2) * w + w / 2);
            int corner = pixels.getAtIndex(JAVA_INT, 5L * w + w - 5);
            assertNotEquals(center, corner);
            save(pixels, w, h, Path.of("target/render-bottle.png"));

            // resize + second scene + wireframe
            viewer.resize(320, 200);
            viewer.clear();
            for (TopoDS_Shape s : DemoShapes.primitives()) {
                viewer.display(s, 0.2, 0.6, 0.3, 0, OcctViewer.DisplayMode.WIREFRAME);
            }
            viewer.setView(OcctViewer.ViewOrientation.TOP);
            MemorySegment small = arena.allocate(320L * 200 * 4);
            assertTrue(viewer.render(small, 320 * 4));
            save(small, 320, 200, Path.of("target/render-primitives.png"));

            // shaded model with sharp edges (face boundaries drawn)
            viewer.clear();
            viewer.display(DemoShapes.bracket(), 0.7, 0.4, 0.1, 0, OcctViewer.DisplayMode.SHADED);
            viewer.setView(OcctViewer.ViewOrientation.ISO);
            assertTrue(viewer.render(small, 320 * 4));
            save(small, 320, 200, Path.of("target/render-bracket.png"));

            // simulated rotation with the mouse (AIS_ViewController)
            viewer.mouseButtons(100, 100, OcctViewer.MOUSE_LEFT, 0);
            viewer.mouseMove(160, 120, OcctViewer.MOUSE_LEFT, 0);
            viewer.mouseButtons(160, 120, 0, 0);
            assertTrue(viewer.render(small, 320 * 4));
        }
    }
}
