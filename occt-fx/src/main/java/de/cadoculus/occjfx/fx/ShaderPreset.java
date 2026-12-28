package de.cadoculus.occjfx.fx;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A named set of the four stage sources of the custom programs (see {@link OcctShaders#of}) and
 * the scene settings they are made for.
 * <p>
 * As text (files of the {@link ShaderEditor}) a preset is one GLSL file with section lines:
 * <pre>
 * //// name: Toon
 * //// option: shadows=false, darkBackground=false, transparent=false
 * //// face.vertex
 * ...
 * //// face.fragment
 * ...
 * //// line.vertex
 * ...
 * //// line.fragment
 * ...
 * </pre>
 *
 * @param name           shown in the preset list
 * @param faceVertex     vertex stage of faces
 * @param faceFragment   fragment stage of faces
 * @param lineVertex     vertex stage of edges and wires
 * @param lineFragment   fragment stage of edges and wires
 * @param shadows        made for the sun light with shadows ({@link OcctViewer#setShadowLight})
 * @param darkBackground made for a dark background
 * @param transparent    the fragment shaders write alpha: draw blended, hidden surfaces shine
 *                       through ({@link OcctViewer#setShaderBlending})
 */
public record ShaderPreset(String name, String faceVertex, String faceFragment, String lineVertex,
                           String lineFragment, boolean shadows, boolean darkBackground, boolean transparent) {

    private static final String MARK = "////";
    private static final List<String> SECTIONS = List.of("face.vertex", "face.fragment", "line.vertex", "line.fragment");

    /** OpenCascade's look: the sample programs ({@link OcctShaders#sample}). */
    public static ShaderPreset openCascade() {
        return new ShaderPreset("OpenCascade look (default)", OcctShaders.resource("occjfx_face.vs"),
                OcctShaders.resource("occjfx_face.fs"), OcctShaders.resource("occjfx_line.vs"),
                OcctShaders.resource("occjfx_line.fs"), false, false, false);
    }

    /** Cel shading: banded light, hard highlight, dark silhouettes and ink edges. */
    public static ShaderPreset toon() {
        return new ShaderPreset("Toon", OcctShaders.resource("presets/shadow_face.vs"),
                OcctShaders.resource("presets/toon_face.fs"), OcctShaders.resource("occjfx_line.vs"),
                OcctShaders.resource("presets/toon_line.fs"), false, false, false);
    }

    /** Dark bodies lit by a sun with shadows, glowing silhouettes and pulsing neon edges. */
    public static ShaderPreset neon() {
        return new ShaderPreset("Neon glow + shadows", OcctShaders.resource("presets/shadow_face.vs"),
                OcctShaders.resource("presets/neon_face.fs"), OcctShaders.resource("occjfx_line.vs"),
                OcctShaders.resource("presets/neon_line.fs"), true, true, false);
    }

    /**
     * X-ray, as MeshLab's: surfaces facing the eye are nearly invisible, surfaces seen edge-on
     * glow, everything blended, so inner and back faces shine through.
     */
    public static ShaderPreset xray() {
        return new ShaderPreset("X-ray", OcctShaders.resource("occjfx_face.vs"),
                OcctShaders.resource("presets/xray_face.fs"), OcctShaders.resource("occjfx_line.vs"),
                OcctShaders.resource("presets/xray_line.fs"), false, true, true);
    }

    /**
     * Zebra stripes: a striped room reflected by the surface. Dents, bulges and kinks bend or
     * break the stripes.
     */
    public static ShaderPreset zebra() {
        return new ShaderPreset("Zebra stripes", OcctShaders.resource("occjfx_face.vs"),
                OcctShaders.resource("presets/zebra_face.fs"), OcctShaders.resource("occjfx_line.vs"),
                OcctShaders.resource("occjfx_line.fs"), false, false, false);
    }

    /** The built-in presets. */
    public static List<ShaderPreset> builtIn() {
        return List.of(openCascade(), toon(), neon(), xray(), zebra());
    }

    /** The source of a stage. */
    public String source(ShaderCheck.Stage stage) {
        return switch (stage.source()) {
            case FACE_VERTEX -> faceVertex;
            case FACE_FRAGMENT -> faceFragment;
            case LINE_VERTEX -> lineVertex;
            case LINE_FRAGMENT -> lineFragment;
            default -> throw new IllegalArgumentException("no source for " + stage);
        };
    }

    /** The programs for an attribute schema. */
    public OcctShaders.Sources sources(AttributeSchema schema) {
        return OcctShaders.of(schema, faceVertex, faceFragment, lineVertex, lineFragment);
    }

    /** Same preset with another name. */
    public ShaderPreset withName(String newName) {
        return new ShaderPreset(newName, faceVertex, faceFragment, lineVertex, lineFragment, shadows, darkBackground,
                transparent);
    }

    /** The preset as one text file, see the class comment. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append(MARK).append(" name: ").append(name).append('\n');
        sb.append(MARK).append(" option: shadows=").append(shadows).append(", darkBackground=").append(darkBackground)
                .append(", transparent=").append(transparent).append('\n');
        String[] sources = {faceVertex, faceFragment, lineVertex, lineFragment};
        for (int i = 0; i < SECTIONS.size(); i++) {
            sb.append(MARK).append(' ').append(SECTIONS.get(i)).append('\n').append(sources[i]);
            if (!sources[i].endsWith("\n")) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Reads a preset written by {@link #toText}; a missing section is taken from the OpenCascade
     * preset.
     *
     * @param fallbackName name used if the text has none (e.g. the file name)
     */
    public static ShaderPreset parse(String text, String fallbackName) {
        Map<String, StringBuilder> sections = new LinkedHashMap<>();
        String name = fallbackName;
        boolean shadows = false;
        boolean dark = false;
        boolean transparent = false;
        StringBuilder current = null;
        for (String line : text.split("\\R", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith(MARK)) {
                String key = trimmed.substring(MARK.length()).strip();
                if (key.startsWith("name:")) {
                    name = key.substring(5).strip();
                    continue;
                }
                if (key.startsWith("option:")) {
                    String options = key.substring(7).replace(" ", "");
                    shadows = options.contains("shadows=true");
                    dark = options.contains("darkBackground=true");
                    transparent = options.contains("transparent=true");
                    continue;
                }
                if (SECTIONS.contains(key)) {
                    current = new StringBuilder();
                    sections.put(key, current);
                    continue;
                }
            }
            if (current != null) {
                current.append(line).append('\n');
            }
        }
        if (sections.isEmpty()) {
            throw new IllegalArgumentException("no section " + MARK + " face.vertex / face.fragment / ... found");
        }
        ShaderPreset base = openCascade();
        return new ShaderPreset(name,
                text(sections, "face.vertex", base.faceVertex), text(sections, "face.fragment", base.faceFragment),
                text(sections, "line.vertex", base.lineVertex), text(sections, "line.fragment", base.lineFragment),
                shadows, dark, transparent);
    }

    private static String text(Map<String, StringBuilder> sections, String key, String fallback) {
        StringBuilder sb = sections.get(key);
        return sb == null ? fallback : sb.toString().stripTrailing() + "\n";
    }

    @Override
    public String toString() {
        return name;
    }
}
