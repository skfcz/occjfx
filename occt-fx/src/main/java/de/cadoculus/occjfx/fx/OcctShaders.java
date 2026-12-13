package de.cadoculus.occjfx.fx;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * GLSL programs for objects with user attributes ({@link OcctViewer#displayAttributed}).
 * <p>
 * The {@link #sample sample} programs reproduce OpenCascade's default look (color mode
 * {@link #COLOR_OBJECT}) and can color faces and edges by an attribute ({@link #COLOR_ATTRIBUTE}).
 * Own programs are assembled by {@link #of}: OpenCascade puts its declarations in front
 * ({@code occVertex}, {@code occMaterial_*}, {@code occLight_*}, ...), then come the
 * {@link AttributeSchema#glslDefines() ATTR_* constants} of the schema and the attribute access
 * functions of {@code occjfx_attributes.glsl} ({@code occjfxAttribute(record, slot)},
 * {@code occjfxCurrentRecord()}, {@code occjfxIsHighlighted()}), then the given stage source.
 * The vertex shaders must call {@code occjfxPassRecord()}.
 */
public final class OcctShaders {

    /** Color mode uniform value: OpenCascade look, object colors. */
    public static final int COLOR_OBJECT = 0;
    /** Color mode uniform value: base color from an attribute, see {@link #colorByAttribute}. */
    public static final int COLOR_ATTRIBUTE = 1;

    private static final String DIR = "shaders/";

    /** The four stage sources of the face and line programs. */
    public record Sources(String faceVertex, String faceFragment, String lineVertex, String lineFragment) {
    }

    private OcctShaders() {
    }

    /** The sample programs (resources {@code de/cadoculus/occjfx/fx/shaders/occjfx_*}). */
    public static Sources sample(AttributeSchema schema) {
        return of(schema, resource("occjfx_face.vs"), resource("occjfx_face.fs"), resource("occjfx_line.vs"),
                resource("occjfx_line.fs"));
    }

    /**
     * Own programs: stage sources (without {@code #version}) with the attribute functions in front.
     * A {@code #line} directive in front of each stage source makes the line numbers of compiler
     * messages refer to the stage source.
     */
    public static Sources of(AttributeSchema schema, String faceVertex, String faceFragment, String lineVertex,
                             String lineFragment) {
        String prefix = schema.glslDefines() + resource("occjfx_attributes.glsl")
                // GLSL up to 3.20 (the programs are #version 150): the line after "#line n" is n + 1
                + "\n#line 0\n";
        return new Sources(prefix + faceVertex, prefix + faceFragment, prefix + lineVertex, prefix + lineFragment);
    }

    /** A source file of the sample shaders, e.g. to start an own variant from it. */
    public static String resource(String name) {
        try (InputStream in = OcctShaders.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IllegalArgumentException("no shader resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** Sample programs: OpenCascade's look, colors of the objects. */
    public static void colorByObject(OcctViewer viewer) {
        viewer.setShaderUniform("occjfxColorMode", COLOR_OBJECT);
    }

    /** Sample programs: faces and edges colored by an attribute, values min..max mapped blue..red. */
    public static void colorByAttribute(OcctViewer viewer, AttributeSchema schema, String name, double min, double max) {
        viewer.setShaderUniform("occjfxColorAttribute", schema.slot(name));
        viewer.setShaderUniform("occjfxColorRange", (float) min, (float) max);
        viewer.setShaderUniform("occjfxColorMode", COLOR_ATTRIBUTE);
    }
}
