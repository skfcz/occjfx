package de.cadoculus.occjfx.fx;

import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.EventHandler;
import javafx.geometry.Orientation;
import javafx.geometry.Point3D;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Map;

/**
 * A live editor for the GLSL programs of the attributed objects of an {@link OcctView}, in the
 * spirit of Shadertoy.
 * <ul>
 * <li>four tabs with the stage sources (face / line, fragment / vertex), started from a
 * {@link ShaderPreset} (OpenCascade look, Toon, Neon glow + shadows, X-ray,
 * Zebra stripes, or a file);</li>
 * <li>Ctrl+Enter (or "Apply", or "Auto apply" after a short typing pause) compiles the programs
 * at once ({@link OcctViewer#checkShaders}); errors are listed with stage and line, a click
 * jumps there. Programs that do not compile are not used: the view keeps the last working
 * ones;</li>
 * <li>"Live inputs" feeds the Shadertoy style uniforms {@code iTime}, {@code iResolution},
 * {@code iMouse} and {@code iMouseWorld} (3D point under the mouse) every frame;</li>
 * <li>"Shadows" switches to a sun light casting shadows ({@code occjfxShadow(normal)} in
 * GLSL);</li>
 * <li>"Transparent" draws the objects blended with the alpha the shaders write (x-ray).</li>
 * </ul>
 * The programs only apply to objects shown with {@code displayAttributed}.
 */
public final class ShaderEditor extends BorderPane {

    /** Sun direction of the shadow light: from the upper front left, downwards. */
    private static final double[] SUN = {-0.45, -0.6, -1.0};
    private static final double[] LIGHT_BG = {0.86, 0.89, 0.94, 0.42, 0.47, 0.56};
    private static final double[] DARK_BG = {0.10, 0.10, 0.16, 0.01, 0.01, 0.03};

    private final OcctView view;
    private final AttributeSchema schema;
    private final Map<ShaderCheck.Stage, TextArea> editors = new EnumMap<>(ShaderCheck.Stage.class);
    private final Map<ShaderCheck.Stage, Tab> tabs = new EnumMap<>(ShaderCheck.Stage.class);
    private final TabPane tabPane = new TabPane();
    private final ComboBox<ShaderPreset> presets = new ComboBox<>();
    private final ListView<ShaderCheck.Message> messages = new ListView<>();
    private final Label status = new Label();
    private final Label caret = new Label();
    private final CheckBox autoApply = new CheckBox("Auto apply");
    private final CheckBox liveInputs = new CheckBox("Live inputs");
    private final CheckBox shadows = new CheckBox("Shadows");
    private final CheckBox transparent = new CheckBox("Transparent");
    private final BooleanProperty shadowsOn = new SimpleBooleanProperty(this, "shadows");
    private final ReadOnlyObjectWrapper<ShaderPreset> preset = new ReadOnlyObjectWrapper<>(this, "preset");
    private final PauseTransition typingPause = new PauseTransition(Duration.millis(700));
    private final AnimationTimer inputTimer;
    private final EventHandler<MouseEvent> mouseTracker = this::trackMouse;
    private OcctShaders.Sources lastGood;
    private boolean loading;
    private long startNanos = System.nanoTime();
    private float mouseX, mouseY, clickX, clickY;

    /**
     * @param view   the view whose attributed objects get the programs
     * @param schema attribute schema of these objects (for the ATTR_* constants)
     */
    public ShaderEditor(OcctView view, AttributeSchema schema) {
        this.view = view;
        this.schema = schema;

        for (ShaderCheck.Stage stage : new ShaderCheck.Stage[]{ShaderCheck.Stage.FACE_FRAGMENT,
                ShaderCheck.Stage.FACE_VERTEX, ShaderCheck.Stage.LINE_FRAGMENT, ShaderCheck.Stage.LINE_VERTEX}) {
            TextArea area = new TextArea();
            area.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");
            area.setWrapText(false);
            area.textProperty().addListener((o, a, b) -> edited());
            area.caretPositionProperty().addListener((o, a, b) -> showCaret(area));
            area.focusedProperty().addListener((o, a, b) -> showCaret(area));
            Tab tab = new Tab(stage.label(), area);
            tab.setClosable(false);
            editors.put(stage, area);
            tabs.put(stage, tab);
            tabPane.getTabs().add(tab);
        }

        presets.getItems().setAll(ShaderPreset.builtIn());
        presets.setOnAction(e -> {
            if (presets.getValue() != null && !loading) {
                load(presets.getValue());
            }
        });
        Button apply = new Button("Apply");
        apply.setTooltip(new Tooltip("Compile and use the shaders (Ctrl+Enter)"));
        apply.setOnAction(e -> apply());
        Button revert = new Button("Revert");
        revert.setTooltip(new Tooltip("Reload the selected preset"));
        revert.setOnAction(e -> load(preset.get()));
        Button open = new Button("Open…");
        open.setOnAction(e -> openFile());
        Button save = new Button("Save…");
        save.setOnAction(e -> saveFile());
        autoApply.setSelected(true);
        autoApply.setTooltip(new Tooltip("Apply after a short pause in typing"));
        liveInputs.setTooltip(new Tooltip("Update iTime, iResolution, iMouse and iMouseWorld every frame"));
        liveInputs.selectedProperty().addListener((o, a, on) -> setLiveInputs(on));
        shadows.setTooltip(new Tooltip("Sun light with shadows (occjfxShadow in GLSL)"));
        shadows.selectedProperty().bindBidirectional(shadowsOn);
        shadowsOn.addListener((o, a, on) -> applyShadows(on));
        transparent.setTooltip(new Tooltip("Blend with the alpha of the fragment shaders, hidden surfaces shine through"));
        transparent.selectedProperty().addListener((o, a, on) -> {
            view.getViewer().setShaderBlending(on);
            view.requestRender();
        });

        ToolBar tools = new ToolBar(new Label("Preset:"), presets, apply, revert, open, save, autoApply,
                liveInputs, shadows, transparent);

        messages.setPlaceholder(new Label("no messages"));
        messages.setPrefHeight(110);
        messages.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ShaderCheck.Message m, boolean empty) {
                super.updateItem(m, empty);
                setText(empty || m == null ? null : m.toString());
                setStyle(empty || m == null ? "" : m.error() ? "-fx-text-fill: #c0392b;" : "-fx-text-fill: #b9770e;");
            }
        });
        messages.getSelectionModel().selectedItemProperty().addListener((o, a, m) -> jumpTo(m));

        SplitPane split = new SplitPane(tabPane, messages);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.8);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox statusBar = new HBox(10, status, spacer, caret);
        statusBar.setStyle("-fx-padding: 3 8 3 8;");

        setTop(tools);
        setCenter(split);
        setBottom(statusBar);
        setPrefWidth(620);

        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && e.isShortcutDown()) {
                apply();
                e.consume();
            }
        });
        typingPause.setOnFinished(e -> apply());

        inputTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                updateInputs();
            }
        };
        view.hoveredPointProperty().addListener((o, a, p) -> {
            if (liveInputs.isSelected()) {
                setMouseWorld(p);
            }
        });

        loading = true;
        presets.getSelectionModel().selectFirst();
        loading = false;
        load(presets.getValue());
    }

    // ---- public API ------------------------------------------------------------------------------

    /** The preset loaded last (built in or from a file). */
    public ReadOnlyObjectProperty<ShaderPreset> presetProperty() {
        return preset.getReadOnlyProperty();
    }

    /** Sun light with shadows on / off (the "Shadows" check box). */
    public BooleanProperty shadowsProperty() {
        return shadowsOn;
    }

    /** The current text of the four stages as a preset (named like the loaded one). */
    public ShaderPreset current() {
        ShaderPreset p = preset.get();
        return new ShaderPreset(p != null ? p.name() : "edited", text(ShaderCheck.Stage.FACE_VERTEX),
                text(ShaderCheck.Stage.FACE_FRAGMENT), text(ShaderCheck.Stage.LINE_VERTEX),
                text(ShaderCheck.Stage.LINE_FRAGMENT), shadowsOn.get(), p != null && p.darkBackground(),
                transparent.isSelected());
    }

    /**
     * Replaces the text of one stage (as if typed: applied after the typing pause with "Auto
     * apply").
     */
    public void setSource(ShaderCheck.Stage stage, String source) {
        TextArea area = editors.get(stage.source());
        if (area == null) {
            throw new IllegalArgumentException("no source for " + stage);
        }
        tabPane.getSelectionModel().select(tabs.get(stage.source()));
        area.setText(source);
    }

    /** Puts a preset into the editor, sets its scene settings and applies it. */
    public void load(ShaderPreset p) {
        if (p == null) {
            return;
        }
        loading = true;
        try {
            for (ShaderCheck.Stage stage : editors.keySet()) {
                editors.get(stage).setText(p.source(stage));
                editors.get(stage).positionCaret(0);
            }
            if (!presets.getItems().contains(p)) {
                presets.getItems().add(p);
            }
            presets.setValue(p);
        } finally {
            loading = false;
        }
        preset.set(p);
        double[] bg = p.darkBackground() ? DARK_BG : LIGHT_BG;
        view.getViewer().setBackground(bg[0], bg[1], bg[2], bg[3], bg[4], bg[5]);
        shadowsOn.set(p.shadows());
        transparent.setSelected(p.transparent());
        String all = p.faceFragment() + p.lineFragment() + p.faceVertex() + p.lineVertex();
        liveInputs.setSelected(all.contains("iTime") || all.contains("iMouse"));
        lastGood = null;
        apply();
    }

    /**
     * Compiles the current text and uses it if it compiles; otherwise the view keeps the last
     * working programs and the errors are listed.
     *
     * @return the result of the check
     */
    public ShaderCheck apply() {
        typingPause.stop();
        long t0 = System.nanoTime();
        OcctShaders.Sources sources = current().sources(schema);
        OcctViewer viewer = view.getViewer();
        viewer.setShaders(sources);
        ShaderCheck check = viewer.checkShaders();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (check.ok()) {
            lastGood = sources;
            status.setText(check.log().startsWith("not checked") ? check.log()
                    : String.format("compiled in %d ms%s", ms,
                    check.messages().isEmpty() ? "" : ", " + check.messages().size() + " warning(s)"));
            status.setStyle("-fx-text-fill: #1e8449;");
        } else {
            if (lastGood != null) {
                viewer.setShaders(lastGood);
            }
            status.setText(check.errorCount() + " error(s)"
                    + (lastGood != null ? " – the view shows the last working shaders" : ""));
            status.setStyle("-fx-text-fill: #c0392b;");
        }
        messages.getItems().setAll(check.messages());
        markTabs(check);
        updateInputs();
        view.requestRender();
        return check;
    }

    /** Stops the live inputs; call when the editor is no longer shown. */
    public void dispose() {
        liveInputs.setSelected(false);
        typingPause.stop();
    }

    // ---- editing -----------------------------------------------------------------------------------

    private String text(ShaderCheck.Stage stage) {
        return editors.get(stage).getText();
    }

    private void edited() {
        if (loading) {
            return;
        }
        if (autoApply.isSelected()) {
            typingPause.playFromStart();
        }
    }

    private void showCaret(TextArea area) {
        int pos = area.getCaretPosition();
        String text = area.getText();
        int line = 1;
        int lineStart = 0;
        for (int i = 0; i < pos && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
                lineStart = i + 1;
            }
        }
        caret.setText("Ln " + line + ", Col " + (pos - lineStart + 1));
    }

    private void markTabs(ShaderCheck check) {
        tabs.forEach((stage, tab) -> {
            long n = check.messages().stream().filter(m -> m.stage().source() == stage && m.error()).count();
            tab.setText(stage.label() + (n > 0 ? "  ⚠ " + n : ""));
        });
    }

    /** Shows the stage of a message and selects its line. */
    private void jumpTo(ShaderCheck.Message m) {
        if (m == null || m.stage() == ShaderCheck.Stage.UNKNOWN) {
            return;
        }
        ShaderCheck.Stage stage = m.stage().source();
        tabPane.getSelectionModel().select(tabs.get(stage));
        TextArea area = editors.get(stage);
        if (m.line() > 0) {
            String text = area.getText();
            int start = 0;
            for (int line = 1; line < m.line() && start >= 0; line++) {
                start = text.indexOf('\n', start) + 1;
                if (start == 0) {
                    start = -1;
                }
            }
            if (start >= 0) {
                int end = text.indexOf('\n', start);
                area.selectRange(start, end < 0 ? text.length() : end);
            }
        }
        area.requestFocus();
    }

    // ---- files -------------------------------------------------------------------------------------

    private FileChooser chooser(String title) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("occjfx shader set", "*.glsl"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        return fc;
    }

    private void openFile() {
        File file = chooser("Open shader set").showOpenDialog(window());
        if (file == null) {
            return;
        }
        try {
            String name = file.getName().replaceFirst("\\.glsl$", "");
            load(ShaderPreset.parse(Files.readString(file.toPath(), StandardCharsets.UTF_8), name));
        } catch (IOException | RuntimeException ex) {
            status.setText("cannot read " + file + ": " + ex.getMessage());
            status.setStyle("-fx-text-fill: #c0392b;");
        }
    }

    private void saveFile() {
        FileChooser fc = chooser("Save shader set");
        fc.setInitialFileName(current().name().replaceAll("[^A-Za-z0-9_-]+", "_") + ".glsl");
        File file = fc.showSaveDialog(window());
        if (file == null) {
            return;
        }
        try {
            String name = file.getName().replaceFirst("\\.glsl$", "");
            ShaderPreset saved = current().withName(name);
            Files.writeString(file.toPath(), saved.toText(), StandardCharsets.UTF_8);
            status.setText("saved " + file);
            status.setStyle("");
        } catch (IOException ex) {
            status.setText("cannot write " + file + ": " + ex.getMessage());
            status.setStyle("-fx-text-fill: #c0392b;");
        }
    }

    private Window window() {
        return getScene() != null ? getScene().getWindow() : null;
    }

    // ---- scene settings and Shadertoy style inputs -------------------------------------------------

    private void applyShadows(boolean on) {
        view.getViewer().setShadowLight(on, SUN[0], SUN[1], SUN[2]);
        view.requestRender();
    }

    private void setLiveInputs(boolean on) {
        if (on) {
            startNanos = System.nanoTime();
            view.addEventFilter(MouseEvent.ANY, mouseTracker);
            inputTimer.start();
            setMouseWorld(view.getHoveredPoint());
        } else {
            inputTimer.stop();
            view.removeEventFilter(MouseEvent.ANY, mouseTracker);
        }
    }

    /** Mouse position in pixels with the origin at the bottom left, as gl_FragCoord. */
    private void trackMouse(MouseEvent e) {
        double scale = view.getScene() != null && view.getScene().getWindow() != null
                ? view.getScene().getWindow().getOutputScaleX() : 1.0;
        float x = (float) (e.getX() * scale);
        float y = (float) ((view.getHeight() - e.getY()) * scale);
        if (e.getEventType() == MouseEvent.MOUSE_MOVED || e.getEventType() == MouseEvent.MOUSE_DRAGGED) {
            mouseX = x;
            mouseY = y;
        } else if (e.getEventType() == MouseEvent.MOUSE_PRESSED) {
            mouseX = clickX = x;
            mouseY = clickY = y;
        }
    }

    private void setMouseWorld(Point3D p) {
        view.getViewer().setShaderUniform("iMouseWorld", p == null ? new float[]{0, 0, 0, 0}
                : new float[]{(float) p.getX(), (float) p.getY(), (float) p.getZ(), 1});
    }

    private void updateInputs() {
        OcctViewer viewer = view.getViewer();
        if (liveInputs.isSelected()) {
            viewer.setShaderUniform("iTime", (System.nanoTime() - startNanos) / 1.0e9f);
            viewer.setShaderUniform("iMouse", mouseX, mouseY, clickX, clickY);
        }
        viewer.setShaderUniform("iResolution", viewer.width(), viewer.height(), 1f);
    }
}
