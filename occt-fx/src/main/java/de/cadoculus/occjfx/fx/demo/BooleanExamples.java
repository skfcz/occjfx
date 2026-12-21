package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.ext.Geometry;
import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Cut;
import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Section;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeBox;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeCylinder;
import de.cadoculus.occjfx.occt.breptools.BRepTools;
import de.cadoculus.occjfx.occt.geom.Geom_Surface;
import de.cadoculus.occjfx.occt.gp.gp;
import de.cadoculus.occjfx.occt.gp.gp_Ax2;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topexp.TopExp_Explorer;
import de.cadoculus.occjfx.occt.topods.TopoDS_Face;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.scene.paint.Color;

import java.util.List;

import static de.cadoculus.occjfx.fx.demo.GeometryExample.p;

/**
 * Boolean operations on a surface created from Java: a curved base face (NURBS) minus a solid
 * tool ({@code BRepAlgoAPI_Cut}). The contour of the hole is the intersection of base and tool
 * ({@code BRepAlgoAPI_Section}); when it is empty the tool misses the base, the cut changes
 * nothing, and a warning is logged.
 * <ul>
 *   <li>hole inside: a cylinder completely within the base gives an inner boundary (a hole)</li>
 *   <li>overlapping: a box partially outside the base cuts a notch into its outer boundary</li>
 *   <li>no overlap: a cylinder next to the base; the result is the unchanged base plus a warning</li>
 * </ul>
 */
final class BooleanExamples {

    private static final System.Logger LOG = System.getLogger(BooleanExamples.class.getName());

    static final double LENGTH = 60, WIDTH = 40;
    static final double TOLERANCE = 1e-7;
    static final Color BASE_COLOR = Color.web("#7a9cc6");
    static final Color BASE_CONTOUR = Color.web("#20305a");
    static final Color HOLE_CONTOUR = Color.web("#d02020");

    /** The result of cutting a tool out of the base face. */
    record CutResult(TopoDS_Shape result, TopoDS_Shape holeContour, int holeEdges) {

        boolean overlaps() {
            return holeEdges > 0;
        }
    }

    private BooleanExamples() {
    }

    static List<GeometryExample> all() {
        return List.of(holeInside(), overlapping(), noOverlap());
    }

    /** A cylinder completely within the base: the result has a hole (an inner wire). */
    static GeometryExample holeInside() {
        double x0 = 0;
        gp_Pnt centre = p(x0 + LENGTH / 2, WIDTH / 2, -10);
        TopoDS_Shape tool = new BRepPrimAPI_MakeCylinder(new gp_Ax2(centre, gp.dz()), 9, 30).shape();
        return example("Hole inside", x0, tool, centre, "tool axis");
    }

    /** A box over the corner of the base, partially outside: the result has a notch. */
    static GeometryExample overlapping() {
        double x0 = 90;
        gp_Pnt corner = p(x0 + LENGTH - 15, WIDTH - 12, -10);
        TopoDS_Shape tool = new BRepPrimAPI_MakeBox(corner, 25, 22, 30).shape();
        return example("Overlapping", x0, tool, corner, "tool corner");
    }

    /** A cylinder next to the base: nothing to cut, a warning is logged. */
    static GeometryExample noOverlap() {
        double x0 = 180;
        gp_Pnt centre = p(x0 + LENGTH + 15, WIDTH / 2, -10);
        TopoDS_Shape tool = new BRepPrimAPI_MakeCylinder(new gp_Ax2(centre, gp.dz()), 9, 30).shape();
        return example("No overlap", x0, tool, centre, "tool axis");
    }

    private static GeometryExample example(String name, double x0, TopoDS_Shape tool, gp_Pnt toolPoint, String toolLabel) {
        TopoDS_Face base = baseFace(x0);
        CutResult cut = cut(name, base, tool);
        GeometryExample ex = new GeometryExample(name, BASE_COLOR, p(x0 + LENGTH / 2, -8, 0))
                .shape(cut.result())
                .contour(BRepTools.outerWire(base), BASE_CONTOUR)          // the base before the cut
                .point(toolPoint, toolLabel);
        if (cut.overlaps()) {
            ex.contour(cut.holeContour(), HOLE_CONTOUR);
        } else {
            ex.warning = name + ": the tool does not overlap the base surface, nothing was cut";
        }
        ex.construction.add(tool);                                          // the tool as dashed edges
        return ex;
    }

    /**
     * Cuts the tool out of the base. The section of both is the contour of the hole; without one
     * the shapes do not overlap: the cut returns the base unchanged, which is logged as a warning.
     */
    static CutResult cut(String name, TopoDS_Shape base, TopoDS_Shape tool) {
        TopoDS_Shape contour = new BRepAlgoAPI_Section(base, tool).shape();
        int edges = count(contour, TopAbs_ShapeEnum.TopAbs_EDGE);
        if (edges == 0) {
            LOG.log(System.Logger.Level.WARNING,
                    "Boolean cut \"{0}\": the tool does not overlap the base surface, the result is the unchanged base",
                    name);
        }
        TopoDS_Shape result = new BRepAlgoAPI_Cut(base, tool).shape();
        return new CutResult(result, contour, edges);
    }

    /** The base: a NURBS face of LENGTH x WIDTH starting at (x0, 0), raised in the middle. */
    static TopoDS_Face baseFace(double x0) {
        int n = 3;
        double[] poles = new double[n * n * 3];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int k = (i * n + j) * 3;
                poles[k] = x0 + i * LENGTH / 2;
                poles[k + 1] = j * WIDTH / 2;
                poles[k + 2] = (i == 1 ? 6 : 0) + (j == 1 ? 4 : 0);
            }
        }
        double[] knots = {0, 0, 0, 1, 1, 1};
        Geom_Surface surface = Geometry.bsplineSurface(n, n, poles, null, knots, knots, 2, 2);
        return new BRepBuilderAPI_MakeFace(surface, 0, 1, 0, 1, TOLERANCE).face();
    }

    static int count(TopoDS_Shape shape, TopAbs_ShapeEnum type) {
        int n = 0;
        for (TopExp_Explorer ex = new TopExp_Explorer(shape, type); ex.more(); ex.next()) {
            n++;
        }
        return n;
    }
}
