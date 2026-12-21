package de.cadoculus.occjfx.fx.demo;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.paint.Color;
import de.cadoculus.occjfx.fx.AttributeSchema;
import de.cadoculus.occjfx.fx.AttributeTable;
import de.cadoculus.occjfx.fx.HighlightStyle;
import de.cadoculus.occjfx.fx.OcctShaders;
import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.fx.OcctViewer;
import de.cadoculus.occjfx.fx.Pick;
import de.cadoculus.occjfx.occt.brepgprop.BRepGProp;
import de.cadoculus.occjfx.occt.gprop.GProp_GProps;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;

/**
 * The bottle with user attributes, as an example of what an application does to drive them:
 * <ol>
 * <li>define the attribute fields ({@link AttributeSchema}),</li>
 * <li>fill a table of records ({@link AttributeTable}) and upload it,</li>
 * <li>install shaders that read the records ({@link OcctShaders#sample}),</li>
 * <li>display shapes with attributes, giving faces / edges their records,</li>
 * <li>read the record of a picked face or edge ({@link Pick#record()}).</li>
 * </ol>
 * The bottle body, its bottom and its neck have different records (face attributes), and the
 * profile wire of the bottle, shown below it, has one record for the arcs and one for the
 * straight segments (edge attributes).
 * <p>
 * {@link #changeAttributes} shows how changes reach the GPU: values are changed in the table
 * and records reassigned, then {@link OcctView#syncAttributes()} uploads them, without
 * rebuilding the geometry. {@link #highlightInShader} lets the shader draw selection and hover.
 */
public final class AttributedBottle {

    /** The attribute fields of this example. */
    public static final AttributeSchema SCHEMA = AttributeSchema.of("materialQuality", "assemblyLevel", "partNo");

    static final double WIDTH = 50, HEIGHT = 70, THICKNESS = 30;

    private final AttributeTable table = new AttributeTable(SCHEMA);
    private final int body, bottom, neck, arcs, segments;
    private int bottleId, wireId;
    private int[] edgeRecords = new int[0];
    private int changes;

    public AttributedBottle() {
        // one record per "kind" of entity; any number of faces / edges may share a record
        body = table.add(2, 1, 1001);     // materialQuality, assemblyLevel, partNo
        bottom = table.add(1, 1, 1002);
        neck = table.add(4, 2, 1003);
        arcs = table.add(3, 3, 2001);
        segments = table.add(0, 3, 2002);
    }

    public AttributeTable table() {
        return table;
    }

    /** Shows bottle and profile wire in the view, with the sample shaders. */
    public void show(OcctView view) {
        OcctViewer viewer = view.getViewer();
        // GPU side: attribute table and the programs reading it (both stay valid after clear())
        view.setAttributeTable(table);
        viewer.setShaders(OcctShaders.sample(SCHEMA));

        // faces: the object's record is the default, bottom and neck faces get their own
        TopoDS_Shape bottle = DemoShapes.bottle(WIDTH, HEIGHT, THICKNESS);
        bottleId = view.displayAttributed(bottle, Color.web("#4f7fbf"), body);
        int nbFaces = viewer.subShapeCount(bottleId, Pick.SubShapeType.FACE);
        int[] faceRecords = new int[nbFaces];
        for (int i = 0; i < nbFaces; i++) {
            double z = centroidZ(viewer.subShape(bottleId, Pick.SubShapeType.FACE, i));
            faceRecords[i] = z > HEIGHT + 1e-3 ? neck : z < 1e-3 ? bottom : -1; // -1: object's record
        }
        viewer.setSubShapeRecords(bottleId, Pick.SubShapeType.FACE, faceRecords);

        // edges: a wire (the bottle profile, enlarged, below the bottle)
        TopoDS_Shape profile = DemoShapes.scaledAndLifted(DemoShapes.bottleProfile(WIDTH, THICKNESS), 1.4, -15);
        wireId = view.displayAttributed(profile, Color.web("#2e7d32"), segments);
        int nbEdges = viewer.subShapeCount(wireId, Pick.SubShapeType.EDGE);
        edgeRecords = new int[nbEdges];
        for (int i = 0; i < nbEdges; i++) {
            TopoDS_Shape edge = viewer.subShape(wireId, Pick.SubShapeType.EDGE, i);
            edgeRecords[i] = isStraight(edge) ? segments : arcs;
        }
        viewer.setSubShapeRecords(wireId, Pick.SubShapeType.EDGE, edgeRecords);
        view.fitAll();
    }

    /**
     * Example of changing attributes at run time: every call raises the material quality of all
     * records by one (cyclic 0..4) and swaps the records of the arcs and straight segments of
     * the wire; then one sync shows both.
     *
     * @return a description of the change
     */
    public String changeAttributes(OcctView view) {
        changes++;
        // 1. values: change the table (the GPU copy is updated by syncAttributes)
        for (int record = 0; record < table.size(); record++) {
            table.set(record, "materialQuality", (table.get(record, "materialQuality") + 1) % 5);
        }
        // 2. record assignment: the wire's arcs get the segments' record and vice versa
        for (int i = 0; i < edgeRecords.length; i++) {
            edgeRecords[i] = edgeRecords[i] == arcs ? segments : arcs;
        }
        view.getViewer().setSubShapeRecords(wireId, Pick.SubShapeType.EDGE, edgeRecords);
        // 3. one sync for all of it
        view.syncAttributes();
        return "change " + changes + ": materialQuality +1 for all records, wire records swapped";
    }

    /**
     * Selection and hover drawn by the shader: selected faces / edges blended with
     * {@code selected}, hovered ones with {@code hovered}; null for both = OpenCascade's own
     * highlighting.
     */
    public static void highlightInShader(OcctView view, HighlightStyle selected, HighlightStyle hovered) {
        view.setShaderHighlight(selected, hovered);
    }

    /** Values of a field mapped onto the palette (blue .. red) when coloring by it: {min, max}. */
    public static double[] colorRange(String field) {
        return switch (field) {
            case "materialQuality" -> new double[]{0, 4};
            case "assemblyLevel" -> new double[]{0, 3};
            default -> new double[]{1001, 2002};
        };
    }

    /** The values of a field in the records of this example. */
    public List<Double> values(String field) {
        List<Double> values = new ArrayList<>();
        for (int record = 0; record < table.size(); record++) {
            values.add(table.get(record, field));
        }
        return values;
    }

    /** Sample shaders: OpenCascade's look, or colored by one of the fields. */
    public static void colorBy(OcctView view, String field) {
        if (field == null) {
            OcctShaders.colorByObject(view.getViewer());
        } else {
            double[] range = colorRange(field);
            OcctShaders.colorByAttribute(view.getViewer(), SCHEMA, field, range[0], range[1]);
        }
        view.requestRender();
    }

    /** Text for a picked entity: what it is and its attribute values. */
    public String describe(Pick pick) {
        if (pick == null) {
            return "-";
        }
        return pick + (pick.record() >= 0 ? " " + table.describe(pick.record()) : "");
    }

    static double centroidZ(TopoDS_Shape face) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.surfaceProperties(face, p);
            return p.centreOfMass().z();
        }
    }

    /** An edge is straight when its length equals the distance of its end points. */
    static boolean isStraight(TopoDS_Shape edge) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.linearProperties(edge, p);
            double length = p.mass();
            var ends = DemoShapes.endPoints(edge);
            return Math.abs(length - ends[0].distance(ends[1])) < 1e-6 * Math.max(1, length);
        }
    }
}
