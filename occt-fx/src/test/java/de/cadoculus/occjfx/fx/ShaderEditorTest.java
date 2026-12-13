package de.cadoculus.occjfx.fx;

import de.cadoculus.occjfx.fx.demo.DemoShapes;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeBox;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Shader presets and the compile check of the shader editor: the presets compile, errors come
 * back with stage and line, shadows change the image. Writes target/preset-*.png. Needs X11.
 */
class ShaderEditorTest {

    static final int W = 480, H = 360;

    @Test
    void presetTextRoundTrip() {
        ShaderPreset neon = ShaderPreset.neon();
        ShaderPreset read = ShaderPreset.parse(neon.toText(), "x");
        assertEquals(neon, read);
    }

    @Test
    void parsesDriverMessages() {
        String log = """
                TKOpenGl | Type: Error | ID: 0 | Severity: High | Message:
                  Failed to compile Fragment Shader [occjfx_face_7]. Compilation log:
                0:12(5): error: `foo' undeclared
                0:14(3): warning: unused
                TKOpenGl | Type: Error | ID: 0 | Severity: High | Message:
                  Failed to compile Vertex Shader [occjfx_line_8]. Compilation log:
                0(3) : error C1008: undefined variable "bar"
                TKOpenGl | Type: Error | ID: 0 | Severity: High | Message:
                  Failed to link program object [occjfx_face_9]! Linker log:
                error: fragment shader input `x' has no matching output
                """;
        ShaderCheck check = ShaderCheck.parse(false, log);
        assertEquals(4, check.messages().size(), check.messages().toString());
        assertEquals(new ShaderCheck.Message(ShaderCheck.Stage.FACE_FRAGMENT, 12, 5, true, "error: `foo' undeclared"),
                check.messages().get(0));
        assertFalse(check.messages().get(1).error());
        assertEquals(ShaderCheck.Stage.LINE_VERTEX, check.messages().get(2).stage());
        assertEquals(3, check.messages().get(2).line());
        assertEquals(ShaderCheck.Stage.FACE_LINK, check.messages().get(3).stage());
        assertEquals(3, check.errorCount());
    }

    @Test
    void presetsCompileRenderAndReportErrors() throws Exception {
        Assumptions.assumeTrue(System.getenv("DISPLAY") != null, "no X11 display");
        AttributeSchema schema = AttributeSchema.of("quality");
        AttributeTable table = new AttributeTable(schema);
        int record = table.add(1);
        try (OcctViewer viewer = new OcctViewer(W, H); Arena arena = Arena.ofConfined()) {
            MemorySegment pixels = arena.allocate((long) W * H * 4);
            viewer.setAxesVisible(false);
            viewer.setAttributeTable(table);
            viewer.displayAttributed(DemoShapes.bottle(50, 70, 30), 0.31, 0.5, 0.75, 0,
                    OcctViewer.DisplayMode.SHADED, record);
            viewer.display(new BRepPrimAPI_MakeBox(new gp_Pnt(-60, -60, -2), new gp_Pnt(60, 60, 0)).shape(),
                    0.54, 0.56, 0.6, 0, OcctViewer.DisplayMode.SHADED);
            viewer.setView(OcctViewer.ViewOrientation.ISO);
            viewer.fitAll();
            assertTrue(viewer.render(pixels, W * 4)); // creates the OpenGL context

            for (ShaderPreset preset : ShaderPreset.builtIn()) {
                viewer.setShaders(preset.sources(schema));
                ShaderCheck check = viewer.checkShaders();
                assertTrue(check.ok(), preset.name() + ":\n" + check.log());
                assertEquals(0, check.errorCount(), check.messages().toString());
                viewer.setShadowLight(preset.shadows(), -0.45, -0.6, -1.0);
                viewer.setShaderBlending(preset.transparent());
                viewer.setShaderUniform("iTime", 1.0f);
                viewer.setShaderUniform("iMouseWorld", 0f, -15f, 40f, 1f);
                assertTrue(viewer.render(pixels, W * 4));
                OcctViewerTest.save(pixels, W, H,
                        Path.of("target/preset-" + preset.name().replaceAll("[^A-Za-z]+", "_") + ".png"));
            }

            // neon (with shadows) for the rest
            viewer.setShaderBlending(false);
            viewer.setShaders(ShaderPreset.neon().sources(schema));
            viewer.setShadowLight(true, -0.45, -0.6, -1.0);
            assertTrue(viewer.render(pixels, W * 4));

            // neon with colors by attribute
            OcctShaders.colorByAttribute(viewer, schema, "quality", 0, 4);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/preset-neon-by-attribute.png"));
            OcctShaders.colorByObject(viewer);
            assertTrue(viewer.render(pixels, W * 4));

            // shadows: the neon preset with and without the sun's shadows
            long withShadows = brightness(pixels);
            viewer.setShadowLight(false, 0, 0, 0);
            assertTrue(viewer.render(pixels, W * 4));
            OcctViewerTest.save(pixels, W, H, Path.of("target/preset-neon-no-shadows.png"));
            assertNotEquals(withShadows, brightness(pixels), "shadows change nothing");

            // an error in line 5 of the face fragment stage: reported there
            ShaderPreset toon = ShaderPreset.toon();
            String[] lines = toon.faceFragment().split("\n", -1);
            lines[4] = "float broken = undefinedThing;";
            ShaderPreset bad = new ShaderPreset("bad", toon.faceVertex(), String.join("\n", lines),
                    toon.lineVertex(), toon.lineFragment(), false, false, false);
            viewer.setShaders(bad.sources(schema));
            ShaderCheck check = viewer.checkShaders();
            assertFalse(check.ok());
            ShaderCheck.Message first = check.messages().stream().filter(ShaderCheck.Message::error).findFirst()
                    .orElseThrow(() -> new AssertionError("no error message in\n" + check.log()));
            assertEquals(ShaderCheck.Stage.FACE_FRAGMENT, first.stage(), check.log());
            assertEquals(5, first.line(), check.log());
        }
    }

    static long brightness(MemorySegment pixels) {
        long sum = 0;
        for (int i = 0; i < W * H; i++) {
            int argb = pixels.getAtIndex(JAVA_INT, i);
            sum += ((argb >> 16) & 0xFF) + ((argb >> 8) & 0xFF) + (argb & 0xFF);
        }
        return sum;
    }
}
