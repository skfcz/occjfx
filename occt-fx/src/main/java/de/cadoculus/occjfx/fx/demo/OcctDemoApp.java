package de.cadoculus.occjfx.fx.demo;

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
import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.fx.ShaderEditor;
import de.cadoculus.occjfx.fx.ColorLegend;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeBox;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.fx.OcctViewer;
import de.cadoculus.occjfx.occt.OcctLibrary;
import de.cadoculus.occjfx.occt.brep.BRep_Builder;
import de.cadoculus.occjfx.occt.brepgprop.BRepGProp;
import de.cadoculus.occjfx.occt.breptools.BRepTools;
import de.cadoculus.occjfx.occt.gprop.GProp_GProps;
import de.cadoculus.occjfx.occt.ifselect.IFSelect_ReturnStatus;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_Reader;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_StepModelType;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_Writer;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Demo: OpenCascade models created through the generated Java (FFM) binding, displayed in a
 * JavaFX application by the native offscreen OCCT renderer.
 */
public class OcctDemoApp extends Application {

    private static final String OCCT_LOOK = "OpenCascade look";

    private OcctView view;
    private final ComboBox<String> colorBy = new ComboBox<>();
    private final CheckBox shaderHighlight = new CheckBox("Highlight in shader");
    private final ColorPicker selectedColor = new ColorPicker();
    private final Slider highlightAmount = new Slider(0, 1, 0.7);
    private final Slider highlightTransparency = new Slider(0, 0.9, 0.0);
    private final Label status = new Label();
    private final Label hoverLabel = new Label("hover: -");
    private final Label pointLabel = new Label(formatPoint(null));
    private AttributedBottle attributed;
    private final List<TopoDS_Shape> shapes = new ArrayList<>();
    private final ToggleButton shaderEditorButton = new ToggleButton("Shader editor");
    private final ToggleButton legendButton = new ToggleButton("Legend");
    private final ColorLegend legend = new ColorLegend();
    private ShaderEditor shaderEditor;
    private BorderPane root;
    private int floorId = -1;
    private Color shapesColor = Color.GRAY;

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

        // color mode of the sample shaders (objects shown by "Attributes")
        colorBy.getItems().setAll(OCCT_LOOK);
        colorBy.getItems().addAll(AttributedBottle.SCHEMA.names());
        colorBy.setValue(OCCT_LOOK);
        colorBy.setOnAction(e -> {
            AttributedBottle.colorBy(view, OCCT_LOOK.equals(colorBy.getValue()) ? null : colorBy.getValue());
            updateLegend();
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
                new Separator(), wire, persp, new Label("Select:"), selMode,
                new Separator(), shaderEditorButton);

        // user attributes: the bottle sample, changing attributes at run time, shader highlighting
        shaderHighlight.setSelected(true);
        selectedColor.setValue(Color.web("#ff8c00"));
        for (Slider sl : new Slider[]{highlightAmount, highlightTransparency}) {
            sl.setPrefWidth(90);
            sl.valueProperty().addListener((o, a, b) -> applyHighlight());
        }
        shaderHighlight.setOnAction(e -> applyHighlight());
        selectedColor.setOnAction(e -> applyHighlight());
        ToolBar attrTools = new ToolBar(new Label("Attributes:"),
                button("Show", this::showAttributed),
                button("Change attributes", this::changeAttributes),
                new Label("Color:"), colorBy, legendButton,
                new Separator(), shaderHighlight, new Label("selected:"), selectedColor,
                new Label("amount"), highlightAmount, new Label("transparency"), highlightTransparency);
        shaderEditorButton.setTooltip(new Tooltip("Edit the GLSL programs of the attributed objects live"));
        shaderEditorButton.setOnAction(e -> toggleShaderEditor());

        view.getSelection().addListener((ListChangeListener<TopoDS_Shape>) c -> describeSelection());
        // callbacks: entity under the mouse and selection, with object id, face / edge index and
        // the attribute record (for objects shown by "Attributes")
        view.setOnHover(pick -> hoverLabel.setText("hover: " + describe(pick)));
        view.setOnSelect(picks -> {
            if (!picks.isEmpty() && picks.getFirst().record() >= 0) {
                StringBuilder sb = new StringBuilder("selected: ");
                picks.forEach(p -> sb.append(describe(p)).append("  "));
                status.setText(sb.toString());
            }
            System.out.println("onSelect " + picks);
        });
        view.errorProperty().addListener((o, a, msg) -> status.setText("Error: " + msg));
        // 3D point under the mouse: first hit of the pick ray through the mouse position
        pointLabel.setStyle("-fx-font-family: monospace;");
        pointLabel.setMinWidth(Region.USE_PREF_SIZE);
        view.hoveredPointProperty().addListener((o, a, p) -> pointLabel.setText(formatPoint(p)));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label hint = new Label("left: rotate · middle: pan · right/wheel: zoom · click: select");
        HBox statusBar = new HBox(10, status, spacer, pointLabel,
                new Separator(javafx.geometry.Orientation.VERTICAL), hoverLabel,
                new Separator(javafx.geometry.Orientation.VERTICAL), hint);
        statusBar.setPadding(new Insets(4, 8, 4, 8));

        // the legend lies on top of the 3D view, shown / hidden by the "Legend" button
        legendButton.setTooltip(new Tooltip("Show the attribute values and their colors on the 3D view"));
        legend.visibleProperty().bind(legendButton.selectedProperty());
        javafx.scene.layout.StackPane viewPane = new javafx.scene.layout.StackPane(view, legend);
        javafx.scene.layout.StackPane.setAlignment(legend, javafx.geometry.Pos.TOP_RIGHT);
        javafx.scene.layout.StackPane.setMargin(legend, new Insets(10));
        updateLegend();
        root = new BorderPane(viewPane, new javafx.scene.layout.VBox(tools, attrTools), null, statusBar, null);
        stage.setScene(new Scene(root, 1280, 800));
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
                        // the attribute sample: colored by material quality, hover and select a face
                        showAttributed();
                        colorBy.setValue("materialQuality");
                        colorBy.getOnAction().handle(null);
                        legendButton.setSelected(true);
                        javafx.animation.PauseTransition attr = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.7));
                        attr.setOnFinished(e4 -> {
                            fire(javafx.scene.input.MouseEvent.MOUSE_MOVED, cx, cy, false);
                            view.requestRender();
                            javafx.animation.PauseTransition click = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.3));
                            click.setOnFinished(e6 -> {
                                fire(javafx.scene.input.MouseEvent.MOUSE_PRESSED, cx, cy, true);
                                fire(javafx.scene.input.MouseEvent.MOUSE_RELEASED, cx, cy, false);
                            });
                            click.play();
                            javafx.animation.PauseTransition fin = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.9));
                            fin.setOnFinished(e5 -> {
                                System.out.println("attributes: " + status.getText() + " | " + hoverLabel.getText()
                                        + " | " + pointLabel.getText());
                                fire(javafx.scene.input.MouseEvent.MOUSE_MOVED, 5, 5, false); // hover off
                                javafx.animation.PauseTransition shot = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.4));
                                shot.setOnFinished(e7 -> {
                                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-attributes.png")));
                                    changeAttributes();
                                    javafx.animation.PauseTransition changed = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(0.5));
                                    changed.setOnFinished(e8 -> {
                                        System.out.println("changed: " + status.getText());
                                        saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-changed.png")));
                                        shaderEditorSnapshots(stage, snapshot, cx, cy);
                                    });
                                    changed.play();
                                });
                                shot.play();
                            });
                            fin.play();
                        });
                        attr.play();
                    });
                    end.play();
                });
                later.play();
            });
            wait.play();
        }
    }

    /** Non interactive check of the shader editor: neon preset, toon preset, a compile error. */
    private void shaderEditorSnapshots(Stage stage, String snapshot, double cx, double cy) {
        // a clean scene: the bottle without selection, OpenCascade colors, iso view
        colorBy.setValue(OCCT_LOOK);
        colorBy.getOnAction().handle(null);
        showAttributed();
        view.getViewer().setView(OcctViewer.ViewOrientation.ISO);
        view.fitAll();
        shaderEditorButton.setSelected(true);
        toggleShaderEditor();
        shaderEditor.load(de.cadoculus.occjfx.fx.ShaderPreset.neon());
        List<Runnable> steps = List.of(
                () -> fire(javafx.scene.input.MouseEvent.MOUSE_MOVED, view.getWidth() / 2, view.getHeight() / 2, false),
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-shader-neon.png")));
                    shaderEditor.load(de.cadoculus.occjfx.fx.ShaderPreset.toon());
                },
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-shader-toon.png")));
                    String fs = shaderEditor.current().faceFragment().replace("vec3  aColor = aBase.rgb * aBand;",
                            "vec3  aColor = aBase.rgb * aBand + undefinedThing;");
                    shaderEditor.setSource(de.cadoculus.occjfx.fx.ShaderCheck.Stage.FACE_FRAGMENT, fs);
                    shaderEditor.apply();
                },
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-shader-error.png")));
                    // a part instead of the bottle: the edited programs apply to it as well
                    shaderEditor.load(de.cadoculus.occjfx.fx.ShaderPreset.neon());
                    show(Color.web("#b5651d"), DemoShapes.bracket());
                },
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-shader-bracket.png")));
                    shaderEditor.load(de.cadoculus.occjfx.fx.ShaderPreset.xray());
                },
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-shader-xray.png")));
                    shaderEditor.load(de.cadoculus.occjfx.fx.ShaderPreset.openCascade());
                    shaderEditorButton.setSelected(false);
                    toggleShaderEditor();
                },
                () -> {
                    saveSnapshot(stage.getScene().snapshot(null), new File(snapshot.replace(".png", "-bracket-closed.png")));
                    javafx.application.Platform.exit();
                });
        javafx.animation.SequentialTransition seq = new javafx.animation.SequentialTransition();
        for (Runnable step : steps) {
            javafx.animation.PauseTransition p = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.0));
            p.setOnFinished(e -> step.run());
            seq.getChildren().add(p);
        }
        seq.play();
    }

    private static String formatPoint(javafx.geometry.Point3D p) {
        return p == null ? "X: -  Y: -  Z: -"
                : String.format(java.util.Locale.US, "X: %.2f  Y: %.2f  Z: %.2f", p.getX(), p.getY(), p.getZ());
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

    private String describe(de.cadoculus.occjfx.fx.Pick pick) {
        return attributed != null ? attributed.describe(pick) : pick == null ? "-" : pick.toString();
    }

    /** Changes values and records of the attribute sample and shows them (one sync). */
    private void changeAttributes() {
        if (attributed == null) {
            showAttributed();
        }
        status.setText(attributed.changeAttributes(view));
        updateLegend();
    }

    /**
     * Selection / hover of attributed objects drawn by the shader (selected: chosen color, amount
     * and transparency; hovered: light blue), or by OpenCascade if switched off.
     */
    private void applyHighlight() {
        boolean on = shaderHighlight.isSelected();
        selectedColor.setDisable(!on);
        highlightAmount.setDisable(!on);
        highlightTransparency.setDisable(!on);
        if (on) {
            AttributedBottle.highlightInShader(view,
                    de.cadoculus.occjfx.fx.HighlightStyle.of(selectedColor.getValue(), highlightAmount.getValue(),
                            highlightTransparency.getValue()),
                    de.cadoculus.occjfx.fx.HighlightStyle.of(Color.web("#7fd7ff"), 0.5, 0));
        } else {
            AttributedBottle.highlightInShader(view, null, null);
        }
    }

    /** The bottle with user attributes per face and its profile wire with attributes per edge. */
    private void showAttributed() {
        view.clear();
        shapes.clear();
        floorId = -1;
        attributed = new AttributedBottle();
        attributed.show(view);
        updateLegend();
        applyHighlight();
        if (shaderEditor != null && shaderEditorButton.isSelected()) {
            shaderEditor.apply(); // the bottle sets the sample programs: use the edited ones again
            updateFloor();
        }
        status.setText("attributes " + AttributedBottle.SCHEMA.names() + ", hover / click faces and edges, "
                + "color by an attribute");
    }

    /**
     * Shows / hides the shader editor next to the view. It edits the programs of the attributed
     * objects: while it is open, parts (Bottle, Bracket, Primitives, Open…) are displayed as
     * attributed objects, so the edited programs apply to them; with nothing displayed, the
     * attributed bottle is shown.
     */
    private void toggleShaderEditor() {
        if (!shaderEditorButton.isSelected()) {
            root.setRight(null);
            if (shaderEditor != null) {
                shaderEditor.dispose();
            }
            redisplayParts(); // back to OpenCascade's programs
            return;
        }
        if (attributed == null && shapes.isEmpty()) {
            showAttributed();
        } else {
            redisplayParts();
        }
        if (shaderEditor == null) {
            shaderEditor = new ShaderEditor(view, AttributedBottle.SCHEMA);
            shaderEditor.shadowsProperty().addListener((o, a, on) -> updateFloor());
        } else {
            shaderEditor.apply();
        }
        updateFloor();
        root.setRight(shaderEditor);
    }

    /** A floor below the scene while the editor's shadows are on, to catch the shadows. */
    private void updateFloor() {
        boolean wanted = shaderEditor != null && shaderEditorButton.isSelected() && shaderEditor.shadowsProperty().get();
        if (!wanted && floorId >= 0) {
            view.remove(floorId);
            floorId = -1;
        } else if (wanted && floorId < 0) {
            double[] b = view.getViewer().boundingBox();
            if (b == null) {
                return;
            }
            double size = Math.max(b[3] - b[0], b[4] - b[1]) * 1.2;
            double cx = (b[0] + b[3]) / 2, cy = (b[1] + b[4]) / 2;
            TopoDS_Shape floor = new BRepPrimAPI_MakeBox(new gp_Pnt(cx - size, cy - size, b[2] - 2),
                    new gp_Pnt(cx + size, cy + size, b[2])).shape();
            floorId = view.display(floor, Color.web("#8a8f99"));
        }
    }

    /** The legend for the current "Color" choice and the attribute values of the bottle. */
    private void updateLegend() {
        String field = colorBy.getValue();
        if (field == null || OCCT_LOOK.equals(field)) {
            legend.showMessage("Legend", "colors of the objects – choose an attribute under \"Color\"");
        } else if (attributed == null) {
            legend.showMessage(field, "no attribute values: show the bottle with \"Show\"");
        } else {
            double[] range = AttributedBottle.colorRange(field);
            legend.showAttribute(field, range[0], range[1], attributed.values(field));
        }
    }

    /** Parts are drawn by the edited programs while the shader editor is open. */
    private boolean partsUseShaders() {
        return shaderEditor != null && shaderEditorButton.isSelected();
    }

    /** Displays a part: as attributed object (record 0) while the shader editor is open. */
    private void displayPart(TopoDS_Shape shape, Color color) {
        if (partsUseShaders()) {
            view.displayAttributed(shape, color, 0);
        } else {
            view.display(shape, color);
        }
    }

    /** Displays the current parts again (switching between OpenCascade's and the edited programs), same camera. */
    private void redisplayParts() {
        if (shapes.isEmpty()) {
            return;
        }
        OcctViewer.Camera camera = view.getViewer().getCamera();
        view.clear();
        floorId = -1;
        for (TopoDS_Shape s : shapes) {
            displayPart(s, shapesColor);
        }
        view.getViewer().setCamera(camera.eyeX(), camera.eyeY(), camera.eyeZ(), camera.centerX(), camera.centerY(),
                camera.centerZ(), camera.upX(), camera.upY(), camera.upZ(),
                camera.perspective() ? camera.fovy() : camera.orthoHeight(), camera.perspective());
        updateFloor();
        view.requestRender();
    }

    private void show(Color color, TopoDS_Shape... newShapes) {
        long t0 = System.nanoTime();
        view.clear();
        attributed = null;
        updateLegend();
        floorId = -1;
        shapes.clear();
        shapesColor = color;
        for (TopoDS_Shape s : newShapes) {
            displayPart(s, color);
            shapes.add(s);
        }
        view.fitAll();
        updateFloor();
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
