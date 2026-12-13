package de.cadoculus.occjfx.fx;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The fields of user attribute records, e.g. {@code materialQuality}, {@code assemblyLevel}.
 * <p>
 * Every field is one float in the record; integers are stored exactly up to 2^24. Four fields
 * share one vec4 of the attribute texture, in the order given. Shaders address a field by its
 * slot, for which {@link #glslDefines()} generates named constants:
 * <pre>{@code
 * #define ATTR_MATERIAL_QUALITY 0
 * #define ATTR_ASSEMBLY_LEVEL   1
 * ...
 * float q = occjfxAttribute(occjfxCurrentRecord(), ATTR_MATERIAL_QUALITY);
 * }</pre>
 */
public final class AttributeSchema {

    private final List<String> names;
    private final Map<String, Integer> slots = new HashMap<>();

    private AttributeSchema(List<String> names) {
        if (names.isEmpty()) {
            throw new IllegalArgumentException("an attribute schema needs at least one field");
        }
        this.names = List.copyOf(names);
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (!name.matches("[A-Za-z][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("not a valid attribute name: " + name);
            }
            if (slots.put(name, i) != null) {
                throw new IllegalArgumentException("duplicate attribute name: " + name);
            }
        }
    }

    /** Creates a schema with the given field names (letters, digits, underscore). */
    public static AttributeSchema of(String... names) {
        return new AttributeSchema(List.of(names));
    }

    public List<String> names() {
        return names;
    }

    public int size() {
        return names.size();
    }

    /** Slot (index) of a field. */
    public int slot(String name) {
        Integer slot = slots.get(name);
        if (slot == null) {
            throw new IllegalArgumentException("unknown attribute " + name + ", known: " + names);
        }
        return slot;
    }

    /** Number of vec4 texels per record. */
    public int vec4PerRecord() {
        return (names.size() + 3) / 4;
    }

    /** GLSL constant name of a field: {@code materialQuality} → {@code ATTR_MATERIAL_QUALITY}. */
    public static String glslName(String name) {
        return "ATTR_" + name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }

    /** {@code #define} lines with the slot of every field, to be put in front of the shaders. */
    public String glslDefines() {
        StringBuilder sb = new StringBuilder("// generated from the AttributeSchema\n");
        sb.append("#define OCCJFX_ATTRIBUTE_COUNT ").append(names.size()).append('\n');
        for (int i = 0; i < names.size(); i++) {
            sb.append("#define ").append(glslName(names.get(i))).append(' ').append(i).append('\n');
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "AttributeSchema" + names;
    }
}
