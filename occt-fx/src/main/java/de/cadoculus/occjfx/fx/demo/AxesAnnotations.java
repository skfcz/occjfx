package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.occt.ais.AIS_InteractiveObject;
import de.cadoculus.occjfx.occt.ais.AIS_Plane;
import de.cadoculus.occjfx.occt.ais.AIS_Shape;
import de.cadoculus.occjfx.occt.ais.AIS_Trihedron;
import de.cadoculus.occjfx.occt.aspect.Aspect_TypeOfLine;
import de.cadoculus.occjfx.occt.geom.Geom_Axis2Placement;
import de.cadoculus.occjfx.occt.geom.Geom_Plane;
import de.cadoculus.occjfx.occt.gp.gp;
import de.cadoculus.occjfx.occt.gp.gp_Ax2;
import de.cadoculus.occjfx.occt.gp.gp_Dir;
import de.cadoculus.occjfx.occt.gp.gp_Pln;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_DatumParts;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_DimensionArrowOrientation;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_DimensionAspect;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_DimensionTextHorizontalPosition;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_LineAspect;
import de.cadoculus.occjfx.occt.prsdim.PrsDim_AngleDimension;
import de.cadoculus.occjfx.occt.prsdim.PrsDim_LengthDimension;
import de.cadoculus.occjfx.occt.quantity.Quantity_Color;
import de.cadoculus.occjfx.occt.quantity.Quantity_TypeOfColor;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * The visualization objects of the binding (hybrid API) in the axes demo, with their controls:
 * <ul>
 *   <li>line type and width of the axis lines: the {@code AIS_Shape} behind a displayed shape,
 *       restyled with a {@code Prs3d_LineAspect};</li>
 *   <li>an {@code AIS_Plane} (the XY plane under the X axis) and an {@code AIS_Trihedron};</li>
 *   <li>a {@code PrsDim_LengthDimension} along the X axis and a {@code PrsDim_AngleDimension}
 *       between the X and Z axes, styled with a {@code Prs3d_DimensionAspect}: flyout, arrows,
 *       text position and height, 2D/3D text, units.</li>
 * </ul>
 * All objects are created once, attached to the viewer before they are styled, and shown / hidden
 * with {@code display} / {@code remove}; changes of displayed objects are shown with
 * {@code redisplay}.
 */
final class AxesAnnotations {

    /** Line types offered for the axis lines. */
    enum LineStyle {
        SOLID("Solid", Aspect_TypeOfLine.Aspect_TOL_SOLID),
        DASH("Dashed", Aspect_TypeOfLine.Aspect_TOL_DASH),
        DOT("Dotted", Aspect_TypeOfLine.Aspect_TOL_DOT),
        DOTDASH("Dot-dash", Aspect_TypeOfLine.Aspect_TOL_DOTDASH);

        final String label;
        final Aspect_TypeOfLine type;

        LineStyle(String label, Aspect_TypeOfLine type) {
            this.label = label;
            this.type = type;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Arrow placement of the dimensions. */
    enum Arrows {
        INTERNAL("inside", Prs3d_DimensionArrowOrientation.Prs3d_DAO_Internal),
        EXTERNAL("outside", Prs3d_DimensionArrowOrientation.Prs3d_DAO_External),
        FIT("fit", Prs3d_DimensionArrowOrientation.Prs3d_DAO_Fit);

        final String label;
        final Prs3d_DimensionArrowOrientation value;

        Arrows(String label, Prs3d_DimensionArrowOrientation value) {
            this.label = label;
            this.value = value;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Horizontal text position of the dimensions. */
    enum TextPosition {
        CENTER("center", Prs3d_DimensionTextHorizontalPosition.Prs3d_DTHP_Center),
        LEFT("left", Prs3d_DimensionTextHorizontalPosition.Prs3d_DTHP_Left),
        RIGHT("right", Prs3d_DimensionTextHorizontalPosition.Prs3d_DTHP_Right),
        FIT("fit", Prs3d_DimensionTextHorizontalPosition.Prs3d_DTHP_Fit);

        final String label;
        final Prs3d_DimensionTextHorizontalPosition value;

        TextPosition(String label, Prs3d_DimensionTextHorizontalPosition value) {
            this.label = label;
            this.value = value;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private record StyledLine(int id, Color color) {
    }

    private final OcctView view;
    private final List<StyledLine> lines = new ArrayList<>();

    // ---- controls
    final ComboBox<LineStyle> lineStyle = new ComboBox<>();
    final ComboBox<Integer> lineWidth = new ComboBox<>();
    final CheckBox plane = new CheckBox("Plane");
    final CheckBox trihedron = new CheckBox("Trihedron");
    final CheckBox length = new CheckBox("Length");
    final CheckBox angle = new CheckBox("Angle");
    final Slider flyout = new Slider(-60, 60, 30);
    final ComboBox<Arrows> arrows = new ComboBox<>();
    final ComboBox<TextPosition> textPosition = new ComboBox<>();
    final Spinner<Integer> textHeight = new Spinner<>(4, 40, 14);
    final CheckBox text3d = new CheckBox("3D text");
    final CheckBox units = new CheckBox("Units");

    // ---- objects of the binding, created once
    private final AIS_Plane planeObject;
    private final AIS_Trihedron trihedronObject;
    private final PrsDim_LengthDimension lengthObject;
    private final PrsDim_AngleDimension angleObject;
    private int planeId = -1, trihedronId = -1, lengthId = -1, angleId = -1;

    AxesAnnotations(OcctView view) {
        this.view = view;

        // XY plane under the X axis: centred on the X range, a little larger than the Y range
        // attach before styling: some OCCT setters read the viewer's default aspects
        planeObject = new AIS_Plane(new Geom_Plane(new gp_Pnt(0, 0, 0), gp.dz()), new gp_Pnt(95, 0, 0));
        view.attach(planeObject);
        planeObject.setSize(230, 60);
        planeObject.setColor(qcolor(Color.web("#6a8fc8")));
        planeObject.setTransparency(0.7);

        // a local coordinate system above the X axis, turned by 30 degrees about Z
        trihedronObject = new AIS_Trihedron(new Geom_Axis2Placement(new gp_Ax2(new gp_Pnt(150, 0, 15), gp.dz(),
                new gp_Dir(Math.cos(Math.toRadians(30)), Math.sin(Math.toRadians(30)), 0))));
        view.attach(trihedronObject);
        trihedronObject.setSize(25);
        trihedronObject.setDatumPartColor(Prs3d_DatumParts.Prs3d_DatumParts_XAxis, qcolor(Color.RED));
        trihedronObject.setDatumPartColor(Prs3d_DatumParts.Prs3d_DatumParts_YAxis, qcolor(Color.GREEN));
        trihedronObject.setDatumPartColor(Prs3d_DatumParts.Prs3d_DatumParts_ZAxis, qcolor(Color.BLUE));
        trihedronObject.setArrowColor(Prs3d_DatumParts.Prs3d_DatumParts_XArrow, qcolor(Color.RED));
        trihedronObject.setArrowColor(Prs3d_DatumParts.Prs3d_DatumParts_YArrow, qcolor(Color.GREEN));
        trihedronObject.setArrowColor(Prs3d_DatumParts.Prs3d_DatumParts_ZArrow, qcolor(Color.BLUE));
        trihedronObject.setTextColor(qcolor(Color.web("#303030")));   // default yellow is unreadable on grey

        // the whole X axis (-10 .. 200) and the right angle between the X and Z axes
        lengthObject = new PrsDim_LengthDimension(new gp_Pnt(-10, 0, 0), new gp_Pnt(200, 0, 0),
                new gp_Pln(new gp_Pnt(0, 0, 0), gp.dz()));
        angleObject = new PrsDim_AngleDimension(new gp_Pnt(30, 0, 0), new gp_Pnt(0, 0, 0), new gp_Pnt(0, 0, 30));
        view.attach(lengthObject);
        view.attach(angleObject);
        lengthObject.setModelUnits("mm");   // the angle keeps its defaults: model rad, display deg
        lengthObject.setDisplayUnits("mm");

        lineStyle.getItems().setAll(LineStyle.values());
        lineStyle.setValue(LineStyle.SOLID);
        lineWidth.getItems().setAll(1, 2, 3, 4, 5);
        lineWidth.setValue(1);
        arrows.getItems().setAll(Arrows.values());
        arrows.setValue(Arrows.FIT);
        textPosition.getItems().setAll(TextPosition.values());
        textPosition.setValue(TextPosition.CENTER);
        flyout.setPrefWidth(110);
        flyout.setTooltip(new Tooltip("Distance of the length dimension line from the X axis"));
        textHeight.setPrefWidth(70);
        text3d.setTooltip(new Tooltip("Text drawn in the dimension plane (model units) instead of facing the camera (pixels)"));
        units.setTooltip(new Tooltip("Show the unit (mm, deg) after the value"));

        lineStyle.setOnAction(e -> applyLineStyle());
        lineWidth.setOnAction(e -> applyLineStyle());
        plane.setOnAction(e -> planeId = toggle(plane.isSelected(), planeObject, planeId, false));
        trihedron.setOnAction(e -> trihedronId = toggle(trihedron.isSelected(), trihedronObject, trihedronId, false));
        length.setOnAction(e -> {
            applyDimensionStyle();
            lengthId = toggle(length.isSelected(), lengthObject, lengthId, true);
        });
        angle.setOnAction(e -> {
            applyDimensionStyle();
            angleId = toggle(angle.isSelected(), angleObject, angleId, true);
        });
        flyout.valueProperty().addListener((o, a, b) -> applyDimensionStyle());
        arrows.setOnAction(e -> applyDimensionStyle());
        textPosition.setOnAction(e -> applyDimensionStyle());
        textHeight.valueProperty().addListener((o, a, b) -> applyDimensionStyle());
        text3d.setOnAction(e -> applyDimensionStyle());
        units.setOnAction(e -> applyDimensionStyle());
    }

    /** Two tool bars: axis line style, plane, trihedron (+ extra controls) / dimensions and their style. */
    Node toolBars(Node... extra) {
        ToolBar objects = new ToolBar(
                new Label("Axis line:"), lineStyle, new Label("width"), lineWidth,
                new Separator(), plane, trihedron);
        objects.getItems().addAll(extra);
        ToolBar dimensions = new ToolBar(
                new Label("Dimensions:"), length, angle,
                new Separator(), new Label("flyout"), flyout,
                new Label("arrows"), arrows, new Label("text"), textPosition,
                new Label("height"), textHeight, text3d, units);
        return new VBox(objects, dimensions);
    }

    /** Registers a displayed axis line (an {@code AIS_Shape}) for the line style controls. */
    void addAxisLine(int id, Color color) {
        lines.add(new StyledLine(id, color));
        applyLineStyle(lines.getLast());
    }

    /** Everything on, for the screenshots of {@code --snapshot}. */
    void showAll() {
        lineStyle.setValue(LineStyle.DASH);
        lineWidth.setValue(2);
        applyLineStyle();
        for (CheckBox box : List.of(plane, trihedron, length, angle)) {
            box.setSelected(true);
            box.getOnAction().handle(null); // the handlers only read the check box state
        }
    }

    private void applyLineStyle() {
        lines.forEach(this::applyLineStyle);
    }

    /** The AIS_Shape behind a displayed shape: width and line type, then redisplay. */
    private void applyLineStyle(StyledLine line) {
        AIS_InteractiveObject obj = view.object(line.id());
        AIS_Shape shape = obj == null ? null : AIS_Shape.downcast(obj);
        if (shape == null) {
            return;
        }
        int width = lineWidth.getValue();
        shape.setWidth(width);
        shape.attributes().setWireAspect(new Prs3d_LineAspect(qcolor(line.color()), lineStyle.getValue().type, width));
        view.redisplay(line.id());
    }

    /** One dimension aspect for both dimensions, built from the controls. */
    private void applyDimensionStyle() {
        Prs3d_DimensionAspect aspect = new Prs3d_DimensionAspect();
        aspect.setCommonColor(qcolor(Color.web("#303030")));
        aspect.makeText3d(text3d.isSelected());
        aspect.makeTextShaded(text3d.isSelected());
        aspect.textAspect().setHeight(textHeight.getValue());
        aspect.makeUnitsDisplayed(units.isSelected());
        aspect.setArrowOrientation(arrows.getValue().value);
        aspect.setTextHorizontalPosition(textPosition.getValue().value);
        aspect.arrowAspect().setLength(4);
        aspect.setExtensionSize(4);

        lengthObject.setDimensionAspect(aspect);
        lengthObject.setFlyout(flyout.getValue());
        angleObject.setDimensionAspect(aspect);
        angleObject.setFlyout(20); // radius of the arc (0 would be a degenerate arc)
        if (lengthId > 0) {
            view.redisplay(lengthId);
        }
        if (angleId > 0) {
            view.redisplay(angleId);
        }
    }

    /** Shows or hides an object of the binding; returns its id, -1 if hidden. */
    private int toggle(boolean on, AIS_InteractiveObject object, int id, boolean selectable) {
        if (on && id < 0) {
            return view.display(object, selectable);
        }
        if (!on && id > 0) {
            view.remove(id);
            return -1;
        }
        return id;
    }

    static Quantity_Color qcolor(Color c) {
        return new Quantity_Color(c.getRed(), c.getGreen(), c.getBlue(), Quantity_TypeOfColor.Quantity_TOC_RGB);
    }
}
