package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.ext.Geometry;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.gc.GC_MakeArcOfCircle;
import de.cadoculus.occjfx.occt.gc.GC_MakeArcOfEllipse;
import de.cadoculus.occjfx.occt.gc.GC_MakeSegment;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_Ellipse;
import de.cadoculus.occjfx.occt.gp.gp;
import de.cadoculus.occjfx.occt.gp.gp_Ax2;
import de.cadoculus.occjfx.occt.gp.gp_Circ;
import de.cadoculus.occjfx.occt.gp.gp_Elips;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import javafx.scene.paint.Color;

import java.util.List;

import static de.cadoculus.occjfx.fx.demo.GeometryExample.p;

/**
 * Curves created from Java, side by side in the XY plane: the geometry ({@code Geom_*}, made with
 * the {@code GC_*} factories or {@link Geometry}) becomes an edge ({@code BRepBuilderAPI_MakeEdge})
 * that the viewer can show.
 */
final class CurveExamples {

    private CurveExamples() {
    }

    static List<GeometryExample> all() {
        return List.of(line(), arc60(), ellipse(), nurbs(), combination());
    }

    /** A straight line segment from a start to an end point. */
    static GeometryExample line() {
        gp_Pnt start = p(0, 0, 0), end = p(40, 25, 0);
        Geom_Curve segment = new GC_MakeSegment(start, end).value();
        return new GeometryExample("Line", Color.web("#c03030"), p(20, -14, 0))
                .shape(edge(segment))
                .point(start, "start").point(end, "end");
    }

    /** A circular arc of 60 degrees: centre, radius, start and end angle. */
    static GeometryExample arc60() {
        gp_Pnt centre = p(70, 0, 0);
        double radius = 30;
        gp_Circ circle = new gp_Circ(new gp_Ax2(centre, gp.dz()), radius);   // in the XY plane
        Geom_Curve arc = new GC_MakeArcOfCircle(circle, 0, Math.toRadians(60), true).value();
        gp_Pnt start = arc.value(arc.firstParameter()), end = arc.value(arc.lastParameter());
        return new GeometryExample("Arc 60°", Color.web("#2f7d32"), p(85, -14, 0))
                .shape(edge(arc))
                .point(centre, "centre").point(start, "start").point(end, "end")
                .line(centre, start).line(centre, end);
    }

    /** A full ellipse: centre, major radius along X, minor radius along Y. */
    static GeometryExample ellipse() {
        gp_Pnt centre = p(150, 10, 0);
        double major = 30, minor = 15;
        Geom_Ellipse ellipse = new Geom_Ellipse(new gp_Ax2(centre, gp.dz(), gp.dx()), major, minor);
        gp_Pnt majorVertex = p(centre.x() + major, centre.y(), 0), minorVertex = p(centre.x(), centre.y() + minor, 0);
        return new GeometryExample("Ellipse", Color.web("#1f5fbf"), p(150, -14, 0))
                .shape(edge(ellipse))
                .point(centre, "centre").point(majorVertex, "major").point(minorVertex, "minor")
                .line(centre, majorVertex).line(centre, minorVertex);
    }

    /**
     * A NURBS curve of degree 3 through 6 control points (poles). The clamped knot vector makes it
     * start and end in the first and last pole; the weight 3 of pole P3 pulls the curve towards it.
     */
    static GeometryExample nurbs() {
        double[] poles = {
                210, 0, 0,
                220, 30, 0,
                240, -10, 0,
                255, 35, 0,
                270, 0, 0,
                285, 20, 0};
        double[] weights = {1, 1, 1, 3, 1, 1};
        double[] knots = {0, 0, 0, 0, 1, 2, 3, 3, 3, 3};   // #poles + degree + 1 values
        Geom_Curve curve = Geometry.bsplineCurve(poles, weights, knots, 3);
        GeometryExample ex = new GeometryExample("NURBS", Color.web("#8e3fb0"), p(247, -14, 0)).shape(edge(curve));
        addPoles(ex, poles, true);
        return ex;
    }

    /**
     * A closed wire of the curve types above, each starting where the previous one ends: line,
     * 60° arc, half ellipse, NURBS curve and a closing line.
     */
    static GeometryExample combination() {
        GeometryExample ex = new GeometryExample("Combination", Color.web("#c07000"), p(345, -14, 0));

        // line along +X
        gp_Pnt a = p(310, 0, 0), b = p(340, 0, 0);
        Geom_Curve line = new GC_MakeSegment(a, b).value();

        // 60° arc tangent to the line: centre above its end point, from -90° to -30°
        gp_Pnt arcCentre = p(340, 20, 0);
        Geom_Curve arc = new GC_MakeArcOfCircle(new gp_Circ(new gp_Ax2(arcCentre, gp.dz()), 20),
                Math.toRadians(-90), Math.toRadians(-30), true).value();
        gp_Pnt c = arc.value(arc.lastParameter());

        // upper half of an ellipse whose left vertex is the end of the arc
        double major = 15, minor = 10;
        gp_Pnt ellipseCentre = p(c.x() + major, c.y(), 0);
        Geom_Curve halfEllipse = new GC_MakeArcOfEllipse(
                new gp_Elips(new gp_Ax2(ellipseCentre, gp.dz(), gp.dx()), major, minor), 0, Math.PI, true).value();
        gp_Pnt d = p(ellipseCentre.x() + major, ellipseCentre.y(), 0);   // right vertex

        // NURBS curve from the right vertex of the ellipse up and back, ending above the start
        double[] poles = {
                d.x(), d.y(), 0,
                d.x() + 15, d.y() + 20, 0,
                d.x() - 10, 50, 0,
                325, 45, 0,
                310, 30, 0};
        Geom_Curve nurbs = Geometry.bsplineCurve(poles, null, new double[]{0, 0, 0, 0, 1, 2, 2, 2, 2}, 3);

        // closing line back to the start
        gp_Pnt e = p(310, 30, 0);
        Geom_Curve closing = new GC_MakeSegment(e, a).value();

        List<TopoDS_Edge> edges = List.of(edge(line), edge(arc), edge(halfEllipse), edge(nurbs), edge(closing));
        ex.shape(Geometry.connectEdges(edges, 1e-6));   // one wire

        ex.point(a, "start").point(b, null).point(c, null).point(d, null).point(e, null)
                .point(arcCentre, "centre").point(ellipseCentre, "centre")
                .line(arcCentre, b).line(arcCentre, c);
        addPoles(ex, poles, false);
        return ex;
    }

    /** Control points as driving points (labelled P0, P1, ... if wanted) and the control polygon. */
    static void addPoles(GeometryExample ex, double[] poles, boolean labels) {
        int n = poles.length / 3;
        for (int i = 0; i < n; i++) {
            gp_Pnt pole = p(poles[3 * i], poles[3 * i + 1], poles[3 * i + 2]);
            ex.point(pole, labels ? "P" + i : null);
            if (i > 0) {
                ex.line(p(poles[3 * i - 3], poles[3 * i - 2], poles[3 * i - 1]), pole);
            }
        }
    }

    static TopoDS_Edge edge(Geom_Curve curve) {
        return new BRepBuilderAPI_MakeEdge(curve).edge();
    }
}
