package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.fx.Pick;
import de.cadoculus.occjfx.occt.ais.AIS_Shape;
import de.cadoculus.occjfx.occt.aspect.Aspect_TypeOfLine;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakePolygon;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.graphic3d.Graphic3d_MaterialAspect;
import de.cadoculus.occjfx.occt.graphic3d.Graphic3d_NameOfMaterial;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_Drawer;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_LineAspect;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.geometry.Point3D;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.paint.Color;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Numbered planes across the X axis (perpendicular to it) at every second major tick:
 * x = 20, 40, ..., 200, numbered 1, 2, ... Even numbers are red, odd ones blue, all with a light
 * grey border; the plane under the mouse is highlighted in a darker shade of its color. Hovering a plane calls {@link #planeHovered}, which shows its number, its x position
 * and the 3D point under the mouse in a label.
 */
final class AxesPlanes {

    /** One plane: number, position on the X axis and object id in the view. */
    record XPlane(int number, double x, int id) {
    }

    static final double FIRST_X = 20, STEP = 20, LAST_X = 200;
    /** Extent of the planes: the Y and Z ranges of the axes. */
    static final double Y_MIN = -20, Y_MAX = 20, Z_MIN = -5, Z_MAX = 40;
    static final Color EVEN = Color.web("#d03030"), ODD = Color.web("#3050d0"), BORDER = Color.web("#d0d0d0");
    /** Some transparency, so the axes and the planes behind stay visible. */
    static final double TRANSPARENCY = 0.35;

    private final OcctView view;
    private final Map<Integer, XPlane> byId = new LinkedHashMap<>();
    final CheckBox visible = new CheckBox("X planes");
    final Label status = new Label();
    private XPlane hovered;

    AxesPlanes(OcctView view) {
        this.view = view;
        visible.setSelected(true);
        visible.setOnAction(e -> {
            if (visible.isSelected()) {
                show();
            } else {
                hide();
            }
        });
        status.setStyle("-fx-padding: 4 8 4 8; -fx-font-family: monospace;");

        // the function called from the view: the entity under the mouse changed
        view.setOnHover(this::hoverChanged);
        // the 3D point follows the mouse while it moves over the same plane
        view.hoveredPointProperty().addListener((o, a, point) -> planeHovered(hovered, point));
        planeHovered(null, null);
    }

    /** Displays the planes. */
    void show() {
        int number = 1;
        for (double x = FIRST_X; x <= LAST_X + 1e-9; x += STEP, number++) {
            Color color = number % 2 == 0 ? EVEN : ODD;
            int id = view.display(plane(x), color);
            AIS_Shape shape = AIS_Shape.downcast(view.object(id));
            // matt: seen face-on, the default material reflects the headlight and the plane turns white
            Graphic3d_MaterialAspect matt = new Graphic3d_MaterialAspect(Graphic3d_NameOfMaterial.Graphic3d_NOM_PLASTIC);
            matt.setSpecularColor(AxesAnnotations.qcolor(Color.BLACK));
            matt.setColor(AxesAnnotations.qcolor(color));
            shape.setMaterial(matt);
            view.getViewer().setTransparency(id, TRANSPARENCY);
            // light grey border: the face boundary aspect of the AIS_Shape behind the id
            shape.attributes().setFaceBoundaryDraw(true);
            shape.attributes().setFaceBoundaryAspect(
                    new Prs3d_LineAspect(AxesAnnotations.qcolor(BORDER), Aspect_TypeOfLine.Aspect_TOL_SOLID, 1));
            // hover: the plane's own color, darker and nearly opaque (OCCT's default paints it white)
            Prs3d_Drawer hover = new Prs3d_Drawer();
            hover.setColor(AxesAnnotations.qcolor(color.darker()));
            hover.setTransparency(0.1f);
            hover.setDisplayMode(1);
            shape.setDynamicHilightAttributes(hover);
            view.redisplay(id);
            byId.put(id, new XPlane(number, x, id));
        }
    }

    void hide() {
        byId.keySet().forEach(view::remove);
        byId.clear();
        hoverChanged(null);
    }

    /** The rectangle x = const spanning the Y and Z ranges of the axes. */
    static TopoDS_Shape plane(double x) {
        return new BRepBuilderAPI_MakeFace(new BRepBuilderAPI_MakePolygon(
                new gp_Pnt(x, Y_MIN, Z_MIN), new gp_Pnt(x, Y_MAX, Z_MIN),
                new gp_Pnt(x, Y_MAX, Z_MAX), new gp_Pnt(x, Y_MIN, Z_MAX), true).wire()).face();
    }

    private void hoverChanged(Pick pick) {
        hovered = pick == null ? null : byId.get(pick.objectId());
        planeHovered(hovered, view.getHoveredPoint());
    }

    /**
     * Called whenever the plane under the mouse or the point on it changes (plane null: the mouse
     * is not over a plane).
     */
    void planeHovered(XPlane plane, Point3D point) {
        if (plane == null) {
            status.setText("Plane: -   (move the mouse over a plane)");
            return;
        }
        status.setText(String.format(Locale.US, "Plane: %d   at x = %.0f   point: %s", plane.number(), plane.x(),
                point == null ? "-" : String.format(Locale.US, "(%.2f, %.2f, %.2f)", point.getX(), point.getY(),
                        point.getZ())));
    }

    /** The plane with this number, for tests and the snapshot mode. */
    XPlane plane(int number) {
        return byId.values().stream().filter(p -> p.number() == number).findFirst().orElse(null);
    }
}
