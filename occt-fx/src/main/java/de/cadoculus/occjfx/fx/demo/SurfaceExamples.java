package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.ext.Geometry;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.geom.Geom_CylindricalSurface;
import de.cadoculus.occjfx.occt.geom.Geom_Plane;
import de.cadoculus.occjfx.occt.geom.Geom_SphericalSurface;
import de.cadoculus.occjfx.occt.geom.Geom_Surface;
import de.cadoculus.occjfx.occt.gp.gp;
import de.cadoculus.occjfx.occt.gp.gp_Ax3;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.scene.paint.Color;

import java.util.List;

import static de.cadoculus.occjfx.fx.demo.GeometryExample.p;

/**
 * Surfaces created from Java, side by side: the geometry ({@code Geom_*} or {@link Geometry})
 * becomes a face bounded in the surface parameters u, v
 * ({@code BRepBuilderAPI_MakeFace(surface, uMin, uMax, vMin, vMax, tolerance)}).
 */
final class SurfaceExamples {

    static final double TOLERANCE = 1e-7;

    private SurfaceExamples() {
    }

    static List<GeometryExample> all() {
        return List.of(plane(), spherePart(), cylinder(), nurbs());
    }

    /** A rectangle of a plane: location (centre) and normal; u along X, v along Y. */
    static GeometryExample plane() {
        gp_Pnt centre = p(0, 0, 0);
        Geom_Surface plane = new Geom_Plane(centre, gp.dz());
        TopoDS_Shape face = face(plane, -20, 20, -15, 15);
        return new GeometryExample("Plane", Color.web("#7a9cc6"), p(0, -24, 0))
                .shape(face)
                .point(centre, "centre")
                .line(centre, p(0, 0, 15));                    // the normal
    }

    /**
     * Part of a sphere: centre and radius; u is the longitude (here 0..270°, a quarter cut away),
     * v the latitude (here -30°..60°, the poles cut off).
     */
    static GeometryExample spherePart() {
        gp_Pnt centre = p(70, 0, 0);
        double radius = 20;
        Geom_Surface sphere = new Geom_SphericalSurface(new gp_Ax3(centre, gp.dz()), radius);
        TopoDS_Shape face = face(sphere, 0, Math.toRadians(270), Math.toRadians(-30), Math.toRadians(60));
        return new GeometryExample("Sphere part", Color.web("#c6a23a"), p(70, -26, -22))
                .shape(face)
                .point(centre, "centre")
                .line(p(70, 0, -25), p(70, 0, 25))             // the axis
                .line(centre, sphere.value(0, 0))              // radius to u = 0, v = 0
                .line(centre, sphere.value(Math.toRadians(270), 0));
    }

    /** A cylinder: base centre, axis and radius; u around the axis, v along it (0..40). */
    static GeometryExample cylinder() {
        gp_Pnt base = p(130, 0, 0);
        double radius = 12, height = 40;
        Geom_Surface cylinder = new Geom_CylindricalSurface(new gp_Ax3(base, gp.dz()), radius);
        TopoDS_Shape face = face(cylinder, 0, 2 * Math.PI, 0, height);
        gp_Pnt top = p(130, 0, height);
        return new GeometryExample("Cylinder", Color.web("#4f9a6a"), p(130, -18, -4))
                .shape(face)
                .point(base, "base centre").point(top, "top centre")
                .line(p(130, 0, -8), p(130, 0, height + 8))   // the axis
                .line(base, cylinder.value(0, 0));             // radius
    }

    /**
     * A NURBS surface of degree 3 x 3 over a 4 x 4 grid of control points; the clamped knot
     * vectors make the corners of the surface the corner poles. The weight 4 of the pole (1, 2)
     * pulls the surface towards it.
     */
    static GeometryExample nurbs() {
        int nu = 4, nv = 4;
        double x0 = 170, y0 = -30, step = 20;
        double[][] heights = {
                {0, 5, 5, 0},
                {5, 20, 25, 5},
                {5, 10, 15, 5},
                {0, 5, 5, 0}};
        double[] poles = new double[nu * nv * 3];
        double[] weights = new double[nu * nv];
        for (int i = 0; i < nu; i++) {
            for (int j = 0; j < nv; j++) {
                int k = i * nv + j;                            // u major
                poles[3 * k] = x0 + i * step;
                poles[3 * k + 1] = y0 + j * step;
                poles[3 * k + 2] = heights[i][j];
                weights[k] = 1;
            }
        }
        weights[nv + 2] = 4;                                   // pole (1, 2)
        double[] knots = {0, 0, 0, 0, 1, 1, 1, 1};             // #poles + degree + 1 values
        Geom_Surface surface = Geometry.bsplineSurface(nu, nv, poles, weights, knots, knots, 3, 3);
        GeometryExample ex = new GeometryExample("NURBS", Color.web("#a05aa8"), p(200, -40, 0))
                .shape(face(surface, 0, 1, 0, 1));

        // control points and the control net (rows and columns)
        for (int i = 0; i < nu; i++) {
            for (int j = 0; j < nv; j++) {
                gp_Pnt pole = pole(poles, nv, i, j);
                ex.point(pole, null);
                if (i > 0) {
                    ex.line(pole(poles, nv, i - 1, j), pole);
                }
                if (j > 0) {
                    ex.line(pole(poles, nv, i, j - 1), pole);
                }
            }
        }
        return ex;
    }

    private static gp_Pnt pole(double[] poles, int nv, int i, int j) {
        int k = (i * nv + j) * 3;
        return p(poles[k], poles[k + 1], poles[k + 2]);
    }

    static TopoDS_Shape face(Geom_Surface surface, double uMin, double uMax, double vMin, double vMax) {
        return new BRepBuilderAPI_MakeFace(surface, uMin, uMax, vMin, vMax, TOLERANCE).face();
    }
}
