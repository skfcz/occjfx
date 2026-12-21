package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.ext.Geometry;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeWire;
import de.cadoculus.occjfx.occt.brepfill.BRepFill_TypeOfContact;
import de.cadoculus.occjfx.occt.brepoffsetapi.BRepOffsetAPI_MakePipe;
import de.cadoculus.occjfx.occt.brepoffsetapi.BRepOffsetAPI_MakePipeShell;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakePrism;
import de.cadoculus.occjfx.occt.gc.GC_MakeArcOfCircle;
import de.cadoculus.occjfx.occt.gc.GC_MakeSegment;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geomfill.GeomFill_Trihedron;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.gp.gp_Vec;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;
import javafx.scene.paint.Color;

import java.util.List;

import static de.cadoculus.occjfx.fx.demo.GeometryExample.p;

/**
 * Extrusions (sweeps) of a cross section created from Java. The cross section is either a closed
 * curve (a line and an arc, swept to a solid) or an open L shape of two lines (swept to a shell
 * of two faces). Each section starts in the XY plane at the start of its path, which leaves it
 * along +Z.
 * <ul>
 *   <li>simple: along a straight line ({@code BRepPrimAPI_MakePrism})</li>
 *   <li>medium: along a NURBS curve ({@code BRepOffsetAPI_MakePipe}, corrected Frenet frame)</li>
 *   <li>complete: along the same NURBS curve with one orientation vector per control point, turning
 *       from 0° to 10° about the path, so the section twists by 10°
 *       ({@code BRepOffsetAPI_MakePipeShell} with an auxiliary spine)</li>
 * </ul>
 */
final class ExtrusionExamples {

    /** The cross section to sweep. */
    enum Profile {
        CLOSED("closed curve"), L_SHAPE("L shape");

        final String label;

        Profile(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static final double HEIGHT = 65;
    static final double TWIST_DEGREES = 10;
    static final double VECTOR_LENGTH = 15;
    static final double TOLERANCE = 1e-6;

    private ExtrusionExamples() {
    }

    static List<GeometryExample> all(Profile profile) {
        return List.of(simple(profile), medium(profile), complete(profile));
    }

    /** A straight extrusion: the section moved along the vector (0, 0, HEIGHT). */
    static GeometryExample simple(Profile profile) {
        double x0 = 0;
        gp_Pnt start = p(x0, 0, 0), end = p(x0, 0, HEIGHT);
        Section section = section(profile, x0);
        // a face gives a solid, the open L wire a shell of two faces
        TopoDS_Shape result = new BRepPrimAPI_MakePrism(section.sweepable(), new gp_Vec(start, end)).shape();
        GeometryExample ex = new GeometryExample("Straight line", Color.web("#5b8bd0"), p(x0, -16, 0))
                .shape(result)
                .point(start, "start").point(end, "end")
                .line(start, end);
        section.addTo(ex);
        return ex;
    }

    /** Along a NURBS curve: the section follows the curve, kept perpendicular to it. */
    static GeometryExample medium(Profile profile) {
        double x0 = 70;
        double[] poles = spinePoles(x0);
        TopoDS_Wire spine = wire(Geometry.bsplineCurve(poles, null, SPINE_KNOTS, 3));
        Section section = section(profile, x0);
        TopoDS_Shape result = new BRepOffsetAPI_MakePipe(spine, section.sweepable(),
                GeomFill_Trihedron.GeomFill_IsCorrectedFrenet).shape();
        GeometryExample ex = new GeometryExample("NURBS path", Color.web("#4f9a6a"), p(x0, -16, 0)).shape(result);
        CurveExamples.addPoles(ex, poles, true);
        section.addTo(ex);
        return ex;
    }

    /**
     * Along the NURBS curve, oriented by vectors: one vector per control point, perpendicular to
     * the path and turned about it from 0° (first point) to 10° (last point). The control points
     * moved by their vectors are the poles of an auxiliary spine; the sweep keeps the section's
     * orientation pointing from the path to that curve, which twists the section by 10°.
     */
    static GeometryExample complete(Profile profile) {
        double x0 = 150;
        double[] poles = spinePoles(x0);
        double[][] vectors = twistVectors(poles, TWIST_DEGREES, VECTOR_LENGTH);
        double[] auxPoles = auxiliaryPoles(poles, vectors);
        TopoDS_Wire auxiliary = wire(Geometry.bsplineCurve(auxPoles, null, SPINE_KNOTS, 3));
        Section section = section(profile, x0);
        BRepOffsetAPI_MakePipeShell pipe = twistedPipe(section, poles, vectors);
        if (profile == Profile.CLOSED) {
            pipe.makeSolid();
        }
        GeometryExample ex = new GeometryExample("NURBS + vectors, 10° twist", Color.web("#c07000"), p(x0, -16, 0))
                .shape(pipe.shape());
        CurveExamples.addPoles(ex, poles, false);
        for (int i = 0; i < vectors.length; i++) {
            gp_Pnt from = pole(poles, i), to = pole(auxPoles, i);
            String label = i == 0 ? "0°" : i == vectors.length - 1 ? String.format("%.0f°", TWIST_DEGREES) : null;
            ex.line(from, to).point(to, label);
        }
        ex.construction.add(auxiliary);
        section.addTo(ex);
        return ex;
    }

    /** The control points moved by their vectors: the poles of the auxiliary spine. */
    static double[] auxiliaryPoles(double[] poles, double[][] vectors) {
        double[] aux = poles.clone();
        for (int i = 0; i < vectors.length; i++) {
            for (int k = 0; k < 3; k++) {
                aux[3 * i + k] += vectors[i][k];
            }
        }
        return aux;
    }

    /** Sweeps the section along the NURBS path, oriented towards the auxiliary spine. */
    static BRepOffsetAPI_MakePipeShell twistedPipe(Section section, double[] poles, double[][] vectors) {
        TopoDS_Wire spine = wire(Geometry.bsplineCurve(poles, null, SPINE_KNOTS, 3));
        TopoDS_Wire auxiliary = wire(Geometry.bsplineCurve(auxiliaryPoles(poles, vectors), null, SPINE_KNOTS, 3));
        BRepOffsetAPI_MakePipeShell pipe = new BRepOffsetAPI_MakePipeShell(spine);
        pipe.setMode(auxiliary, true, BRepFill_TypeOfContact.BRepFill_NoContact);
        pipe.add(section.wire());   // kept where it is: the sweep moves it relative to the first frame
        pipe.build();
        return pipe;
    }

    // ---- path ---------------------------------------------------------------------------------

    /** Clamped knots for 5 poles of degree 3. */
    static final double[] SPINE_KNOTS = {0, 0, 0, 0, 1, 2, 2, 2, 2};

    /** The NURBS path: starts at (x0, 0, 0) along +Z (the first two poles), then bends in X and Y. */
    static double[] spinePoles(double x0) {
        return new double[]{
                x0, 0, 0,
                x0, 0, 20,
                x0 + 20, 10, 35,
                x0 + 10, 30, 50,
                x0 + 25, 40, HEIGHT};
    }

    /**
     * One vector per pole, perpendicular to the path there: the first is +X; each next one is the
     * previous one projected onto the plane perpendicular to the path (no twist of its own), then
     * turned about the path by its share of the total twist.
     */
    static double[][] twistVectors(double[] poles, double twistDegrees, double length) {
        int n = poles.length / 3;
        double[][] result = new double[n][];
        double[] base = {1, 0, 0};
        for (int i = 0; i < n; i++) {
            // tangent at a pole: from the previous to the next pole (at the ends: the end segment)
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            double[] t = normalize(sub(pole3(poles, b), pole3(poles, a)));
            base = normalize(sub(base, scale(t, dot(base, t))));
            double angle = Math.toRadians(twistDegrees) * i / (n - 1);
            // rotate base about t (Rodrigues; base is perpendicular to t)
            double[] rotated = add(scale(base, Math.cos(angle)), scale(cross(t, base), Math.sin(angle)));
            result[i] = scale(rotated, length);
        }
        return result;
    }

    // ---- cross sections -----------------------------------------------------------------------

    /** A cross section: its wire, and for a closed one the face inside. */
    record Section(TopoDS_Wire wire, TopoDS_Shape face, List<gp_Pnt> points) {

        /** What to sweep: the face (gives a solid) or the open wire (gives faces). */
        TopoDS_Shape sweepable() {
            return face != null ? face : wire;
        }

        void addTo(GeometryExample ex) {
            for (int i = 0; i < points.size(); i++) {
                ex.point(points.get(i), i == 0 ? "section" : null);
            }
        }
    }

    /** The cross section in the XY plane around (x0, 0, 0). */
    static Section section(Profile profile, double x0) {
        if (profile == Profile.CLOSED) {
            // a "D": a straight edge and an arc through three points
            gp_Pnt a = p(x0 - 7, -4, 0), top = p(x0, 6, 0), b = p(x0 + 7, -4, 0);
            Geom_Curve line = new GC_MakeSegment(a, b).value();
            Geom_Curve arc = new GC_MakeArcOfCircle(b, top, a).value();
            TopoDS_Wire wire = Geometry.connectEdges(List.of(edge(line), edge(arc)), TOLERANCE);
            TopoDS_Shape face = new BRepBuilderAPI_MakeFace(wire, true).face();
            return new Section(wire, face, List.of(a, top, b));
        }
        // an L of two lines meeting in the corner
        gp_Pnt top = p(x0 - 5, 9, 0), corner = p(x0 - 5, -4, 0), right = p(x0 + 9, -4, 0);
        TopoDS_Wire wire = new BRepBuilderAPI_MakeWire(
                new BRepBuilderAPI_MakeEdge(top, corner).edge(),
                new BRepBuilderAPI_MakeEdge(corner, right).edge()).wire();
        return new Section(wire, null, List.of(corner, top, right));
    }

    // ---- helpers ------------------------------------------------------------------------------

    static TopoDS_Edge edge(Geom_Curve curve) {
        return new BRepBuilderAPI_MakeEdge(curve).edge();
    }

    static TopoDS_Wire wire(Geom_Curve curve) {
        return new BRepBuilderAPI_MakeWire(edge(curve)).wire();
    }

    static gp_Pnt pole(double[] poles, int i) {
        return p(poles[3 * i], poles[3 * i + 1], poles[3 * i + 2]);
    }

    private static double[] pole3(double[] poles, int i) {
        return new double[]{poles[3 * i], poles[3 * i + 1], poles[3 * i + 2]};
    }

    private static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] scale(double[] a, double s) {
        return new double[]{a[0] * s, a[1] * s, a[2] * s};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] normalize(double[] a) {
        return scale(a, 1 / Math.sqrt(dot(a, a)));
    }
}
