package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.fx.OcctView;
import de.cadoculus.occjfx.fx.OcctViewer;
import de.cadoculus.occjfx.occt.OcctLibrary;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.gp.gp_Pnt;
import de.cadoculus.occjfx.occt.topods.TopoDS_Builder;
import de.cadoculus.occjfx.occt.topods.TopoDS_Compound;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.geometry.Point3D;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Demo: three coordinate axes drawn as edges, with ticks as in a diagram.
 * <ul>
 *   <li>X from -10 to 200, Y from -20 to 20, Z from -5 to 40;</li>
 *   <li>minor ticks (length 1) every 2, major ticks (length 3) every 10, drawn from the axis to
 *       one side;</li>
 *   <li>the side follows the view direction: of two candidate directions per axis, the one that
 *       appears longer on screen is used (X: -Z or -Y, Y: -Z or -X, Z: -X or -Y);</li>
 *   <li>a number at the end of every major tick, always facing the camera (billboard) and placed
 *       beyond the tick end according to the tick's direction on screen;</li>
 *   <li>plain grey background, no antialiasing (crisp 1 pixel lines);</li>
 *   <li>tool bars for the visualization objects of the binding ({@link AxesAnnotations}): line
 *       type and width of the axis lines, plane, trihedron, length and angle dimensions;</li>
 *   <li>numbered planes across the X axis ({@link AxesPlanes}); the plane under the mouse and the
 *       3D point on it are shown in a label below the view.</li>
 * </ul>
 * Start with {@link AxesLauncher}. {@code --snapshot=file.png} saves screenshots of the iso, top,
 * front and right views ({@code file.png}, {@code file-top.png}, ...) and exits.
 */
public class AxesDemoApp extends Application {

    static final double MINOR_STEP = 2;
    static final double MINOR_LENGTH = 1;
    static final double MAJOR_STEP = 10;
    static final double MAJOR_LENGTH = 3;
    /** Background brightness (0 = black, 1 = white): 10 % grey, i.e. 10 % black. */
    static final double BACKGROUND = 0.9;
    /** The other tick direction is used only once it appears this much longer (no flicker). */
    static final double HYSTERESIS = 1.05;
    /** Label text height in pixels. */
    static final double LABEL_HEIGHT = 12;
    /** Gap between tick end and label, model units. */
    static final double LABEL_GAP = 0.6;
    /** Numbers are hidden while an axis appears shorter than this fraction (seen end-on). */
    static final double LABEL_MIN_SCREEN_LENGTH = 0.15;

    /** Unit vector. */
    record Dir(double x, double y, double z) {
        double dot(double vx, double vy, double vz) {
            return x * vx + y * vy + z * vz;
        }
    }

    static final Dir PLUS_X = new Dir(1, 0, 0), PLUS_Y = new Dir(0, 1, 0), PLUS_Z = new Dir(0, 0, 1);
    static final Dir MINUS_X = new Dir(-1, 0, 0), MINUS_Y = new Dir(0, -1, 0), MINUS_Z = new Dir(0, 0, -1);

    /** One axis: direction, range, color and the two candidate tick directions. */
    static final class Axis {
        final Dir dir;
        final double from, to;
        final Color color;
        final Dir[] tickDirs;
        int current = -1; // index into tickDirs
        int id = -1;      // displayed ticks
        int lineId = -1;  // displayed axis line (styled by AxesAnnotations)
        int labelKey = -1; // tick side and label alignment the labels were made for
        final List<Integer> labelIds = new ArrayList<>();

        Axis(Dir dir, double from, double to, Color color, Dir... tickDirs) {
            this.dir = dir;
            this.from = from;
            this.to = to;
            this.color = color;
            this.tickDirs = tickDirs;
        }
    }

    private final List<Axis> axes = List.of(
            new Axis(PLUS_X, -10, 200, Color.RED, MINUS_Z, MINUS_Y),
            new Axis(PLUS_Y, -20, 20, Color.GREEN, MINUS_Z, MINUS_X),
            new Axis(PLUS_Z, -5, 40, Color.BLUE, MINUS_X, MINUS_Y));

    private OcctView view;
    private AxesAnnotations annotations;
    private AxesPlanes planes;

    @Override
    public void start(Stage stage) {
        OcctLibrary.verify();
        view = new OcctView();
        annotations = new AxesAnnotations(view);
        planes = new AxesPlanes(view);
        stage.setScene(new Scene(new BorderPane(view,
                annotations.toolBars(new javafx.scene.control.Separator(), planes.visible), null, planes.status, null),
                1100, 780));
        stage.setTitle("occjfx - axes with ticks");
        stage.show();

        view.getViewer().setBackground(BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND, BACKGROUND);
        // 1 pixel lines: multisampling would draw ticks between pixels at half intensity
        view.getViewer().setAntialiasing(0);
        view.getViewer().setView(OcctViewer.ViewOrientation.ISO);
        // displayed once the view has its size, so that fitting uses the final aspect ratio
        for (Axis axis : axes) {
            // the axis line is an object of its own: its line type and width can change, the ticks stay solid
            axis.lineId = view.getViewer().display(edge(point(axis.dir, axis.from), point(axis.dir, axis.to)),
                    axis.color.getRed(), axis.color.getGreen(), axis.color.getBlue(), 0, OcctViewer.DisplayMode.WIREFRAME);
            annotations.addAxisLine(axis.lineId, axis.color);
        }
        updateTicks();
        planes.show();
        view.fitAll();

        // follow the camera: checked on every pulse, an axis is rebuilt only if its side changes
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                updateTicks();
            }
        }.start();

        String snapshot = getParameters().getNamed().get("snapshot");
        if (snapshot != null) {
            snapshots(stage, snapshot);
        }
    }

    /** Chooses the tick direction of every axis for the current view direction. */
    private void updateTicks() {
        OcctViewer.Camera c = view.getViewer().getCamera();
        double vx = c.centerX() - c.eyeX(), vy = c.centerY() - c.eyeY(), vz = c.centerZ() - c.eyeZ();
        double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (len == 0) {
            return;
        }
        vx /= len;
        vy /= len;
        vz /= len;
        // screen axes: up as given by the camera, right = view x up
        double ux = c.upX(), uy = c.upY(), uz = c.upZ();
        double rx = vy * uz - vz * uy, ry = vz * ux - vx * uz, rz = vx * uy - vy * ux;
        for (Axis axis : axes) {
            int best = axis.current < 0 ? 0 : axis.current;
            for (int i = 0; i < axis.tickDirs.length; i++) {
                double factor = axis.current < 0 ? 1 : HYSTERESIS;
                if (screenLength(axis.tickDirs[i], vx, vy, vz) > factor * screenLength(axis.tickDirs[best], vx, vy, vz)) {
                    best = i;
                }
            }
            if (best != axis.current) {
                axis.current = best;
                if (axis.id >= 0) {
                    view.remove(axis.id);
                }
                axis.id = view.display(ticks(axis.dir, axis.tickDirs[best], axis.from, axis.to), axis.color);
            }
            Dir tick = axis.tickDirs[axis.current];
            // seen end-on, all numbers of the axis would fall on one spot: hide them (align 4)
            int align = screenLength(axis.dir, vx, vy, vz) < LABEL_MIN_SCREEN_LENGTH ? 4
                    : labelAlignment(tick.dot(rx, ry, rz), tick.dot(ux, uy, uz));
            int key = axis.current * 5 + align;
            if (key != axis.labelKey) {
                axis.labelKey = key;
                updateLabels(axis, tick, align);
            }
        }
    }

    /**
     * Where a label goes relative to the tick end, from the tick's direction on screen
     * (sx right, sy up): 0 below, 1 above, 2 left, 3 right of the tick end.
     */
    static int labelAlignment(double sx, double sy) {
        if (Math.abs(sy) >= Math.abs(sx)) {
            return sy < 0 ? 0 : 1;
        }
        return sx < 0 ? 2 : 3;
    }

    /** (Re)creates the numbers at the major ticks of an axis. */
    private void updateLabels(Axis axis, Dir tick, int align) {
        axis.labelIds.forEach(view::remove);
        axis.labelIds.clear();
        if (align == 4) {
            return;
        }
        OcctViewer.HAlign h = switch (align) {
            case 2 -> OcctViewer.HAlign.RIGHT;
            case 3 -> OcctViewer.HAlign.LEFT;
            default -> OcctViewer.HAlign.CENTER;
        };
        OcctViewer.VAlign v = switch (align) {
            case 0 -> OcctViewer.VAlign.TOP;
            case 1 -> OcctViewer.VAlign.BOTTOM;
            default -> OcctViewer.VAlign.CENTER;
        };
        Color color = axis.color.darker();
        double reach = MAJOR_LENGTH + LABEL_GAP;
        for (long i = (long) Math.ceil(axis.from / MAJOR_STEP - 1e-9); i <= (long) Math.floor(axis.to / MAJOR_STEP + 1e-9); i++) {
            double t = i * MAJOR_STEP;
            Point3D at = new Point3D(axis.dir.x() * t + tick.x() * reach, axis.dir.y() * t + tick.y() * reach,
                    axis.dir.z() * t + tick.z() * reach);
            axis.labelIds.add(view.displayText(at, Long.toString(Math.round(t)), color, LABEL_HEIGHT, h, v));
        }
    }

    /** Relative on-screen length of a unit vector for the (unit) view direction v. */
    static double screenLength(Dir d, double vx, double vy, double vz) {
        double dot = d.dot(vx, vy, vz);
        return Math.sqrt(Math.max(0, 1 - dot * dot));
    }

    /**
     * The ticks of an axis as a compound of edges: from the axis along {@code tickDir} at every
     * multiple of {@link #MINOR_STEP} between {@code from} and {@code to} along {@code dir},
     * longer at multiples of {@link #MAJOR_STEP}.
     */
    static TopoDS_Shape ticks(Dir dir, Dir tickDir, double from, double to) {
        TopoDS_Builder builder = new TopoDS_Builder();
        TopoDS_Compound compound = new TopoDS_Compound();
        builder.makeCompound(compound);

        // integer counting avoids accumulating floating point errors
        long first = (long) Math.ceil(from / MINOR_STEP - 1e-9);
        long last = (long) Math.floor(to / MINOR_STEP + 1e-9);
        long minorPerMajor = Math.round(MAJOR_STEP / MINOR_STEP);
        for (long i = first; i <= last; i++) {
            double t = i * MINOR_STEP;
            double length = i % minorPerMajor == 0 ? MAJOR_LENGTH : MINOR_LENGTH;
            gp_Pnt p = point(dir, t);
            gp_Pnt q = new gp_Pnt(p.x() + tickDir.x() * length, p.y() + tickDir.y() * length,
                    p.z() + tickDir.z() * length);
            builder.add(compound, edge(p, q));
        }
        return compound;
    }

    private static gp_Pnt point(Dir dir, double t) {
        return new gp_Pnt(dir.x() * t, dir.y() * t, dir.z() * t);
    }

    static TopoDS_Shape edge(gp_Pnt a, gp_Pnt b) {
        return new BRepBuilderAPI_MakeEdge(a, b).edge();
    }

    /** Screenshots of several views (tick sides differ), then exit. */
    private void snapshots(Stage stage, String file) {
        annotations.showAll();
        String[] suffix = {"", "-top", "-front", "-right"};
        OcctViewer.ViewOrientation[] views = {OcctViewer.ViewOrientation.ISO, OcctViewer.ViewOrientation.TOP,
                OcctViewer.ViewOrientation.FRONT, OcctViewer.ViewOrientation.RIGHT};
        step(stage, file, suffix, views, 0);
    }

    /**
     * Right view (looking along -X): the nearest plane (x = 200, number 10) covers the centre.
     * A synthetic mouse move there must show it in the label.
     */
    private void hoverSnapshot(Stage stage, String file) {
        view.getViewer().setView(OcctViewer.ViewOrientation.RIGHT);
        view.fitAll();
        double x = view.getWidth() / 2, y = view.getHeight() / 2;
        fireMouse(javafx.scene.input.MouseEvent.MOUSE_ENTERED, x, y);
        fireMouse(javafx.scene.input.MouseEvent.MOUSE_MOVED, x, y);
        PauseTransition wait = new PauseTransition(Duration.seconds(0.8));
        wait.setOnFinished(e -> {
            System.out.println("label: " + planes.status.getText());
            OcctDemoApp.saveSnapshot(stage.getScene().snapshot(null), new File(file.replace(".png", "-hover.png")));
            Platform.exit();
        });
        wait.play();
    }

    private void fireMouse(javafx.event.EventType<javafx.scene.input.MouseEvent> type, double x, double y) {
        javafx.geometry.Point2D screen = view.localToScreen(x, y);
        view.fireEvent(new javafx.scene.input.MouseEvent(type, x, y, screen.getX(), screen.getY(),
                javafx.scene.input.MouseButton.NONE, 0, false, false, false, false, false, false, false,
                true, false, true, null));
    }

    private void step(Stage stage, String file, String[] suffix, OcctViewer.ViewOrientation[] views, int i) {
        if (i == views.length) {
            hoverSnapshot(stage, file);
            return;
        }
        view.getViewer().setView(views[i]);
        view.fitAll();
        PauseTransition wait = new PauseTransition(Duration.seconds(i == 0 ? 1.5 : 0.7));
        wait.setOnFinished(e -> {
            OcctDemoApp.saveSnapshot(stage.getScene().snapshot(null), new File(file.replace(".png", suffix[i] + ".png")));
            step(stage, file, suffix, views, i + 1);
        });
        wait.play();
    }
}
