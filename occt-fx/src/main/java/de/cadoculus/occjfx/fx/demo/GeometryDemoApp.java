package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.fx.OcctViewer;
import de.cadoculus.occjfx.occt.OcctLibrary;
import de.cadoculus.occjfx.occt.ais.AIS_Point;
import de.cadoculus.occjfx.occt.ais.AIS_Shape;
import de.cadoculus.occjfx.occt.ais.AIS_TextLabel;
import de.cadoculus.occjfx.occt.aspect.Aspect_TypeOfLine;
import de.cadoculus.occjfx.occt.aspect.Aspect_TypeOfMarker;
import de.cadoculus.occjfx.occt.geom.Geom_CartesianPoint;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.graphic3d.Graphic3d_HorizontalTextAlignment;
import de.cadoculus.occjfx.occt.graphic3d.Graphic3d_VerticalTextAlignment;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_IsoAspect;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_LineAspect;
import de.cadoculus.occjfx.occt.prs3d.Prs3d_PointAspect;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Point3D;
import javafx.scene.Scene;
import javafx.collections.FXCollections;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Demo: curves ({@link CurveExamples}), surfaces ({@link SurfaceExamples}), extrusions
 * ({@link ExtrusionExamples}) and boolean operations on surfaces ({@link BooleanExamples})
 * created from Java.
 * The tool bar switches between the two sets and shows or hides the driving points (start / end
 * points, centres, NURBS control points) and the construction lines (radii, axes, control
 * polygons and nets). Start with {@link GeometryLauncher}; {@code --snapshot=file.png} saves
 * screenshots of every set ({@code file-curves.png}, {@code file-surfaces.png},
 * {@code file-extrusions.png}, {@code file-extrusions-l.png}, {@code file-booleans.png}) and exits.
 */
public class GeometryDemoApp extends Application {

    static final double BACKGROUND = 0.9;
    static final Color POINT_COLOR = Color.web("#e06000");
    static final Color LABEL_COLOR = Color.web("#404040");
    static final Color CONSTRUCTION_COLOR = Color.web("#707070");
    /**
     * Graphic3d_ZLayerId_Topmost: drawn after everything else with its own depth buffer, so the
     * driving points and construction lines stay visible inside and behind the surfaces.
     */
    static final int TOPMOST_LAYER = -3;

    private OcctView view;
    private final ToggleButton curves = new ToggleButton("Curves");
    private final ToggleButton surfaces = new ToggleButton("Surfaces");
    private final ToggleButton extrusions = new ToggleButton("Extrusions");
    private final ToggleButton booleans = new ToggleButton("Booleans");
    private final ComboBox<ExtrusionExamples.Profile> profile =
            new ComboBox<>(FXCollections.observableArrayList(ExtrusionExamples.Profile.values()));
    private final CheckBox drivingPoints = new CheckBox("Driving points");
    private final CheckBox construction = new CheckBox("Construction lines");
    private final Label info = new Label();

    private List<GeometryExample> examples = List.of();
    private final List<Integer> pointIds = new ArrayList<>();
    private final List<Integer> constructionIds = new ArrayList<>();

    @Override
    public void start(Stage stage) {
        OcctLibrary.verify();
        view = new OcctView();

        ToggleGroup set = new ToggleGroup();
        curves.setToggleGroup(set);
        surfaces.setToggleGroup(set);
        extrusions.setToggleGroup(set);
        booleans.setToggleGroup(set);
        profile.getSelectionModel().select(ExtrusionExamples.Profile.CLOSED);
        profile.setOnAction(e -> showSet());
        profile.disableProperty().bind(extrusions.selectedProperty().not());
        curves.setSelected(true);
        // keep one of the sets selected
        set.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) {
                old.setSelected(true);
            } else {
                showSet();
            }
        });
        drivingPoints.setSelected(true);
        construction.setSelected(true);
        drivingPoints.setOnAction(e -> updatePoints());
        construction.setOnAction(e -> updateConstruction());
        info.setStyle("-fx-padding: 4 8 4 8;");

        ToolBar tools = new ToolBar(curves, surfaces, extrusions, new Label("section"), profile, booleans,
                new Separator(), drivingPoints, construction);
        stage.setScene(new Scene(new BorderPane(view, tools, null, info, null), 1100, 700));
        stage.setTitle("occjfx - curves, surfaces, extrusions and booleans from Java");
        stage.show();

        view.getViewer().setBackground(BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND);
        showSet();

        String snapshot = getParameters().getNamed().get("snapshot");
        if (snapshot != null) {
            snapshots(stage, snapshot);
        }
    }

    /** Shows the curve, surface or extrusion examples. */
    private void showSet() {
        boolean showCurves = curves.isSelected();
        view.clear();
        pointIds.clear();
        constructionIds.clear();
        examples = showCurves ? CurveExamples.all()
                : surfaces.isSelected() ? SurfaceExamples.all()
                : booleans.isSelected() ? BooleanExamples.all()
                : ExtrusionExamples.all(profile.getValue());
        for (GeometryExample ex : examples) {
            for (TopoDS_Shape shape : ex.shapes) {
                if (showCurves) {
                    // curves: wireframe, 2 pixels wide (the AIS_Shape behind the id)
                    int id = view.getViewer().display(shape, ex.color.getRed(), ex.color.getGreen(),
                            ex.color.getBlue(), 0, OcctViewer.DisplayMode.WIREFRAME);
                    AIS_Shape.downcast(view.object(id)).setWidth(2);
                    view.redisplay(id);
                } else {
                    view.display(shape, ex.color);
                }
            }
            for (GeometryExample.Contour contour : ex.contours) {
                // contours: 3 pixels wide, on top of the surface they lie on
                int id = view.getViewer().display(contour.shape(), contour.color().getRed(),
                        contour.color().getGreen(), contour.color().getBlue(), 0, OcctViewer.DisplayMode.WIREFRAME);
                AIS_Shape shape = AIS_Shape.downcast(view.object(id));
                shape.setWidth(3);
                shape.setZLayer(TOPMOST_LAYER);
                view.redisplay(id);
            }
            view.displayText(new Point3D(ex.labelAt.x(), ex.labelAt.y(), ex.labelAt.z()), ex.name, LABEL_COLOR, 14,
                    OcctViewer.HAlign.CENTER, OcctViewer.VAlign.TOP);
        }
        view.getViewer().setView(showCurves ? OcctViewer.ViewOrientation.TOP : OcctViewer.ViewOrientation.ISO);
        updatePoints();
        updateConstruction();
        view.fitAll();
        List<String> warnings = examples.stream().map(ex -> ex.warning).filter(w -> w != null).toList();
        info.setTextFill(warnings.isEmpty() ? Color.BLACK : Color.web("#b02020"));
        if (!warnings.isEmpty()) {
            info.setText("Warning: " + String.join("; ", warnings));
            return;
        }
        info.setText(showCurves
                ? "Curves: line, 60° circular arc, ellipse, NURBS (degree 3, rational) and a closed wire combining them"
                : surfaces.isSelected()
                ? "Surfaces: plane, part of a sphere, cylinder, NURBS (4 x 4 control points, degree 3 x 3)"
                : "Extrusions of the " + profile.getValue() + ": along a straight line, along a NURBS curve, and along"
                + " the NURBS curve oriented by one vector per control point (twisted by 10°)");
    }

    /** Driving points as AIS_Point markers and AIS_TextLabel labels (objects of the binding), always on top. */
    private void updatePoints() {
        pointIds.forEach(view::remove);
        pointIds.clear();
        if (!drivingPoints.isSelected()) {
            return;
        }
        for (GeometryExample ex : examples) {
            for (GeometryExample.DrivingPoint dp : ex.points) {
                AIS_Point marker = new AIS_Point(new Geom_CartesianPoint(dp.point()));
                view.attach(marker);
                marker.attributes().setPointAspect(new Prs3d_PointAspect(Aspect_TypeOfMarker.Aspect_TOM_O_POINT,
                        AxesAnnotations.qcolor(POINT_COLOR), 2));
                marker.setZLayer(TOPMOST_LAYER);
                pointIds.add(view.display(marker, false));
                if (dp.label() != null) {
                    gp_Pnt p = dp.point();
                    AIS_TextLabel label = new AIS_TextLabel();
                    label.setText(dp.label());
                    label.setPosition(new gp_Pnt(p.x() + 1.5, p.y() + 1.5, p.z()));
                    label.setColor(AxesAnnotations.qcolor(POINT_COLOR.darker()));
                    label.setHeight(12);
                    label.setHJustification(Graphic3d_HorizontalTextAlignment.Graphic3d_HTA_LEFT);
                    label.setVJustification(Graphic3d_VerticalTextAlignment.Graphic3d_VTA_BOTTOM);
                    label.setZLayer(TOPMOST_LAYER);
                    pointIds.add(view.display(label, false));
                }
            }
        }
    }

    /** Construction lines: one dashed grey AIS_Shape per example, always on top. */
    private void updateConstruction() {
        constructionIds.forEach(view::remove);
        constructionIds.clear();
        if (!construction.isSelected()) {
            return;
        }
        for (GeometryExample ex : examples) {
            TopoDS_Shape lines = ex.constructionCompound();
            if (lines == null) {
                continue;
            }
            AIS_Shape shape = new AIS_Shape(lines);
            view.attach(shape);
            shape.setDisplayMode(0); // wireframe
            shape.setZLayer(TOPMOST_LAYER);
            // loose edges use the wire aspect, edges of faces (e.g. a boolean tool) the boundary aspects
            Prs3d_LineAspect dashed = new Prs3d_LineAspect(AxesAnnotations.qcolor(CONSTRUCTION_COLOR),
                    Aspect_TypeOfLine.Aspect_TOL_DASH, 1);
            shape.attributes().setWireAspect(dashed);
            shape.attributes().setFreeBoundaryAspect(dashed);
            shape.attributes().setUnFreeBoundaryAspect(dashed);
            // no isolines (by default one u and one v line on curved faces in wireframe)
            Prs3d_IsoAspect noIsolines = new Prs3d_IsoAspect(AxesAnnotations.qcolor(CONSTRUCTION_COLOR),
                    Aspect_TypeOfLine.Aspect_TOL_DASH, 1, 0);
            shape.attributes().setUIsoAspect(noIsolines);
            shape.attributes().setVIsoAspect(noIsolines);
            constructionIds.add(view.display(shape, false));
        }
    }

    /** Screenshots of every set (extrusions with both sections), then exit. */
    private void snapshots(Stage stage, String file) {
        List<Runnable> steps = List.of(
                () -> {
                },
                () -> surfaces.setSelected(true),
                () -> extrusions.setSelected(true),
                () -> profile.getSelectionModel().select(ExtrusionExamples.Profile.L_SHAPE),
                () -> booleans.setSelected(true));
        List<String> names = List.of("curves", "surfaces", "extrusions", "extrusions-l", "booleans");
        snapshotStep(stage, file, steps, names, 0);
    }

    private void snapshotStep(Stage stage, String file, List<Runnable> steps, List<String> names, int i) {
        if (i == steps.size()) {
            Platform.exit();
            return;
        }
        steps.get(i).run();
        PauseTransition pause = new PauseTransition(Duration.seconds(i == 0 ? 1.5 : 1));
        pause.setOnFinished(e -> {
            OcctDemoApp.saveSnapshot(stage.getScene().snapshot(null),
                    new File(file.replace(".png", "-" + names.get(i) + ".png")));
            snapshotStep(stage, file, steps, names, i + 1);
        });
        pause.play();
    }
}
