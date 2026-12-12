package org.occjfx.fx.demo;

import javafx.application.Application;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.occjfx.fx.OcctView;
import org.occjfx.fx.OcctViewer;
import org.occjfx.occt.OcctLibrary;
import org.occjfx.occt.brep.BRep_Builder;
import org.occjfx.occt.brepgprop.BRepGProp;
import org.occjfx.occt.breptools.BRepTools;
import org.occjfx.occt.gprop.GProp_GProps;
import org.occjfx.occt.ifselect.IFSelect_ReturnStatus;
import org.occjfx.occt.stepcontrol.STEPControl_Reader;
import org.occjfx.occt.stepcontrol.STEPControl_StepModelType;
import org.occjfx.occt.stepcontrol.STEPControl_Writer;
import org.occjfx.occt.topabs.TopAbs_ShapeEnum;
import org.occjfx.occt.topods.TopoDS_Shape;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Demo: OpenCascade models created through the generated Java (FFM) binding, displayed in a
 * JavaFX application by the native offscreen OCCT renderer.
 */
public class OcctDemoApp extends Application {

    private OcctView view;
    private final Label status = new Label();
    private final List<TopoDS_Shape> shapes = new ArrayList<>();

    @Override
    public void start(Stage stage) {
        OcctLibrary.verify();
        view = new OcctView();

        ComboBox<OcctViewer.SelectionMode> selMode = new ComboBox<>();
        selMode.getItems().setAll(OcctViewer.SelectionMode.values());
        selMode.setValue(OcctViewer.SelectionMode.OBJECT);
        selMode.setOnAction(e -> {
            view.getViewer().setSelectionMode(selMode.getValue());
            view.requestRender();
        });
        ToggleButton wire = new ToggleButton("Wireframe");
        wire.setOnAction(e -> {
            view.getViewer().setDisplayMode(wire.isSelected() ? OcctViewer.DisplayMode.WIREFRAME
                    : OcctViewer.DisplayMode.SHADED);
            view.requestRender();
        });
        ToggleButton persp = new ToggleButton("Perspective");
        persp.setOnAction(e -> {
            view.getViewer().setPerspective(persp.isSelected());
            view.requestRender();
        });

        ToolBar tools = new ToolBar(
                button("Bottle", () -> show(Color.web("#4f7fbf"), DemoShapes.bottle(50, 70, 30))),
                button("Bracket", () -> show(Color.web("#b5651d"), DemoShapes.bracket())),
                button("Primitives", () -> show(Color.web("#3c9d5d"), DemoShapes.primitives())),
                button("Open…", () -> open(stage)),
                button("Save STEP…", () -> saveStep(stage)),
                new Separator(),
                view("Iso", OcctViewer.ViewOrientation.ISO), view("Front", OcctViewer.ViewOrientation.FRONT),
                view("Top", OcctViewer.ViewOrientation.TOP), view("Right", OcctViewer.ViewOrientation.RIGHT),
                button("Fit", view::fitAll),
                new Separator(), wire, persp, new Label("Select:"), selMode);

        view.getSelection().addListener((ListChangeListener<TopoDS_Shape>) c -> describeSelection());
        view.errorProperty().addListener((o, a, msg) -> status.setText("Error: " + msg));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label hint = new Label("left: rotate · middle: pan · right/wheel: zoom · click: select");
        HBox statusBar = new HBox(10, status, spacer, hint);
        statusBar.setPadding(new Insets(4, 8, 4, 8));

        BorderPane root = new BorderPane(view, tools, null, statusBar, null);
        stage.setScene(new Scene(root, 1100, 760));
        stage.setTitle("OpenCascade in JavaFX (occjfx) - " + OcctLibrary.CLASS_COUNT + " bound classes, "
                + OcctLibrary.FUNCTION_COUNT + " functions");
        stage.show();

        show(Color.web("#4f7fbf"), DemoShapes.bottle(50, 70, 30));

        String snapshot = getParameters().getNamed().get("snapshot");
        if (snapshot != null) {
            // non interactive check: let a few frames render, then save the whole scene and exit
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.5));
            wait.setOnFinished(e -> {
                System.out.println("OpenGL:\n" + view.getViewer().glInfo());
                saveSnapshot(stage.getScene().snapshot(null), new File(snapshot));
                // drive the view with synthetic JavaFX mouse events: rotate, then click to select a face
                selMode.setValue(OcctViewer.SelectionMode.FACE);
                selMode.getOnAction().handle(null);
                double cx = view.getWidth() / 2, cy = view.getHeight() / 2;
                fire(javafx.scene.input.MouseEvent.MOUSE_PRESSED, cx, cy, true);
                for (int i = 1; i <= 10; i++) {
                    fire(javafx.scene.input.MouseEvent.MOUSE_DRAGGED, cx + 12 * i, cy + 3 * i, true);
                }
                fire(javafx.scene.input.MouseEvent.MOUSE_RELEASED, cx + 120, cy + 30, false);
                javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.5));
                later.setOnFinished(e2 -> {
                    fire(javafx.scene.input.MouseEvent.MOUSE_MOVED, cx, cy, false);
                    fire(javafx.scene.input.MouseEvent.MOUSE_PRESSED, cx, cy, true);
                    fire(javafx.scene.input.MouseEvent.MOUSE_RELEASED, cx, cy, false);
                    javafx.animation.PauseTransition end = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.5));
                    end.setOnFinished(e3 -> {
                        System.out.println("selection after click: " + view.getSelection().size() + " -> " + status.getText());
                        saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-interaction.png")));
                        javafx.application.Platform.exit();
                    });
                    end.play();
                });
                later.play();
            });
            wait.play();
        }
    }

    private void fire(javafx.event.EventType<javafx.scene.input.MouseEvent> type, double x, double y, boolean primaryDown) {
        javafx.geometry.Point2D scr = view.localToScreen(x, y);
        view.fireEvent(new javafx.scene.input.MouseEvent(type, x, y, scr.getX(), scr.getY(),
                javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, primaryDown, false, false,
                true, false, true, null));
    }

    /** Writes a JavaFX image as PNG (without the javafx.swing module). */
    static void saveSnapshot(javafx.scene.image.Image img, File file) {
        int w = (int) img.getWidth(), h = (int) img.getHeight();
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        javafx.scene.image.PixelReader r = img.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setRGB(x, y, r.getArgb(x, y));
            }
        }
        try {
            javax.imageio.ImageIO.write(out, "png", file);
            System.out.println("snapshot written to " + file.getAbsolutePath());
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> {
            try {
                action.run();
            } catch (RuntimeException ex) {
                status.setText("Error: " + ex.getMessage());
                ex.printStackTrace();
            }
        });
        return b;
    }

    private Button view(String text, OcctViewer.ViewOrientation o) {
        return button(text, () -> {
            view.getViewer().setView(o);
            view.requestRender();
        });
    }

    private void show(Color color, TopoDS_Shape... newShapes) {
        long t0 = System.nanoTime();
        view.clear();
        shapes.clear();
        for (TopoDS_Shape s : newShapes) {
            view.display(s, color);
            shapes.add(s);
        }
        view.fitAll();
        status.setText(String.format("%d shape(s), volume %.1f, built and displayed in %d ms", shapes.size(),
                shapes.stream().mapToDouble(OcctDemoApp::volume).sum(), (System.nanoTime() - t0) / 1_000_000));
    }

    static double volume(TopoDS_Shape s) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.volumeProperties(s, p);
            return p.mass();
        }
    }

    static double area(TopoDS_Shape s) {
        try (GProp_GProps p = new GProp_GProps()) {
            BRepGProp.surfaceProperties(s, p);
            return p.mass();
        }
    }

    private void describeSelection() {
        if (view.getSelection().isEmpty()) {
            status.setText("nothing selected");
            return;
        }
        StringBuilder sb = new StringBuilder("selected: ");
        for (TopoDS_Shape s : view.getSelection()) {
            TopAbs_ShapeEnum type = s.shapeType();
            sb.append(type.name().substring("TopAbs_".length()));
            switch (type) {
                case TopAbs_FACE, TopAbs_SHELL -> sb.append(String.format(" (area %.2f)", area(s)));
                case TopAbs_SOLID, TopAbs_COMPOUND, TopAbs_COMPSOLID ->
                        sb.append(String.format(" (volume %.2f)", volume(s)));
                default -> {
                }
            }
            sb.append("  ");
        }
        status.setText(sb.toString());
    }

    private void open(Stage stage) {
        FileChooser fc = new FileChooser();
        fc.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("CAD files", "*.step", "*.stp", "*.STEP",
                "*.STP", "*.brep", "*.brp"));
        File f = fc.showOpenDialog(stage);
        if (f == null) {
            return;
        }
        String name = f.getName().toLowerCase();
        TopoDS_Shape shape;
        if (name.endsWith(".brep") || name.endsWith(".brp")) {
            shape = new TopoDS_Shape();
            if (!BRepTools.read(shape, f.getAbsolutePath(), new BRep_Builder())) {
                throw new IllegalStateException("cannot read " + f);
            }
        } else {
            STEPControl_Reader reader = new STEPControl_Reader();
            if (reader.readFile(f.getAbsolutePath()) != IFSelect_ReturnStatus.IFSelect_RetDone) {
                throw new IllegalStateException("cannot read " + f);
            }
            reader.transferRoots();
            shape = reader.oneShape();
        }
        show(Color.web("#8a8fa3"), shape);
    }

    private void saveStep(Stage stage) {
        if (shapes.isEmpty()) {
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setInitialFileName("model.step");
        File f = fc.showSaveDialog(stage);
        if (f == null) {
            return;
        }
        STEPControl_Writer writer = new STEPControl_Writer();
        for (TopoDS_Shape s : shapes) {
            writer.transfer(s, STEPControl_StepModelType.STEPControl_AsIs);
        }
        IFSelect_ReturnStatus st = writer.write(f.getAbsolutePath());
        status.setText("STEP export: " + st);
    }

    @Override
    public void stop() {
        if (view != null) {
            view.dispose();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
