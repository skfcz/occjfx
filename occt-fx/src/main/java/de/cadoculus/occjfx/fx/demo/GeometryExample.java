package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topods.TopoDS_Builder;
import de.cadoculus.occjfx.occt.topods.TopoDS_Compound;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * One example of {@link CurveExamples} / {@link SurfaceExamples}: the resulting shapes, the
 * points that define them (start / end points, centres, NURBS control points) and construction
 * lines (radii, axes, control polygons and nets) that show how the points drive the geometry.
 */
final class GeometryExample {

    /** A driving point, with an optional label (null: no label). */
    record DrivingPoint(gp_Pnt point, String label) {
    }

    /** A contour (edges or wires) drawn as a thick line in its own color. */
    record Contour(TopoDS_Shape shape, Color color) {
    }

    final String name;
    final Color color;
    final gp_Pnt labelAt;
    final List<TopoDS_Shape> shapes = new ArrayList<>();
    final List<DrivingPoint> points = new ArrayList<>();
    final List<TopoDS_Shape> construction = new ArrayList<>();
    final List<Contour> contours = new ArrayList<>();
    /** A problem found while building the example (null: none), shown below the view. */
    String warning;

    GeometryExample(String name, Color color, gp_Pnt labelAt) {
        this.name = name;
        this.color = color;
        this.labelAt = labelAt;
    }

    GeometryExample shape(TopoDS_Shape shape) {
        shapes.add(shape);
        return this;
    }

    GeometryExample contour(TopoDS_Shape shape, Color color) {
        contours.add(new Contour(shape, color));
        return this;
    }

    GeometryExample point(gp_Pnt p, String label) {
        points.add(new DrivingPoint(p, label));
        return this;
    }

    /** A construction line from a to b. */
    GeometryExample line(gp_Pnt a, gp_Pnt b) {
        construction.add(new BRepBuilderAPI_MakeEdge(a, b).edge());
        return this;
    }

    /** The construction lines as one compound (null if there are none). */
    TopoDS_Shape constructionCompound() {
        if (construction.isEmpty()) {
            return null;
        }
        TopoDS_Builder builder = new TopoDS_Builder();
        TopoDS_Compound compound = new TopoDS_Compound();
        builder.makeCompound(compound);
        construction.forEach(s -> builder.add(compound, s));
        return compound;
    }

    static gp_Pnt p(double x, double y, double z) {
        return new gp_Pnt(x, y, z);
    }
}
