package de.cadoculus.occjfx.fx;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * User attribute records, one row per record, the columns given by an {@link AttributeSchema}.
 * <p>
 * Objects, faces and edges refer to records by number ({@link OcctViewer#displayAttributed},
 * {@link OcctViewer#setSubShapeRecords}); several of them can share one record. The same table is
 * uploaded to the GPU ({@link OcctViewer#setAttributeTable}) for the shaders and used on the
 * Java side to describe picked entities ({@link #describe(int)}). Values not given are 0.
 */
public final class AttributeTable {

    private final AttributeSchema schema;
    private final int stride; // floats per record (vec4 aligned)
    private float[] data = new float[0];
    private int size;
    private long revision;

    public AttributeTable(AttributeSchema schema) {
        this.schema = schema;
        this.stride = schema.vec4PerRecord() * 4;
    }

    public AttributeSchema schema() {
        return schema;
    }

    /** Number of records. */
    public int size() {
        return size;
    }

    /** Incremented on every change, e.g. to upload the table only when needed. */
    public long revision() {
        return revision;
    }

    /** Adds a record with values in schema order; returns its number. */
    public int add(double... values) {
        if (values.length > schema.size()) {
            throw new IllegalArgumentException("record has " + values.length + " values, schema " + schema);
        }
        int record = size;
        ensureCapacity(size + 1);
        size++;
        for (int i = 0; i < values.length; i++) {
            data[record * stride + i] = (float) values[i];
        }
        revision++;
        return record;
    }

    /** Adds a record with the given named values; returns its number. */
    public int add(Map<String, ? extends Number> values) {
        int record = add();
        values.forEach((name, value) -> set(record, name, value.doubleValue()));
        return record;
    }

    public void set(int record, String name, double value) {
        check(record);
        data[record * stride + schema.slot(name)] = (float) value;
        revision++;
    }

    public double get(int record, String name) {
        check(record);
        return data[record * stride + schema.slot(name)];
    }

    /** All values of a record by name, in schema order. */
    public Map<String, Double> values(int record) {
        check(record);
        Map<String, Double> values = new LinkedHashMap<>();
        for (String name : schema.names()) {
            values.put(name, get(record, name));
        }
        return values;
    }

    /** Short text, e.g. {@code #2 {materialQuality=3, assemblyLevel=1}}; "-" for no record. */
    public String describe(int record) {
        if (record < 0 || record >= size) {
            return "-";
        }
        StringBuilder sb = new StringBuilder("#").append(record).append(" {");
        Map<String, Double> values = values(record);
        int i = 0;
        for (Map.Entry<String, Double> e : values.entrySet()) {
            double v = e.getValue();
            sb.append(i++ > 0 ? ", " : "").append(e.getKey()).append('=')
                    .append(v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v));
        }
        return sb.append('}').toString();
    }

    /** The values as uploaded to the GPU: size() records of stride() floats. */
    float[] toArray() {
        return Arrays.copyOf(data, Math.max(1, size) * stride);
    }

    /** Floats per record (a multiple of 4). */
    int stride() {
        return stride;
    }

    private void check(int record) {
        if (record < 0 || record >= size) {
            throw new IndexOutOfBoundsException("record " + record + " of " + size);
        }
    }

    private void ensureCapacity(int records) {
        if (records * stride > data.length) {
            data = Arrays.copyOf(data, Math.max(records, Math.max(16, size * 2)) * stride);
        }
    }
}
