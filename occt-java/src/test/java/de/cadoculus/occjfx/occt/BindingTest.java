package de.cadoculus.occjfx.occt;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Cut;
import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Fuse;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeWire;
import de.cadoculus.occjfx.occt.brepfilletapi.BRepFilletAPI_MakeFillet;
import de.cadoculus.occjfx.occt.brepgprop.BRepGProp;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeBox;
import de.cadoculus.occjfx.occt.brepprimapi.BRepPrimAPI_MakeCylinder;
import de.cadoculus.occjfx.occt.breptools.BRepTools;
import de.cadoculus.occjfx.occt.gc.GC_MakeSegment;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.geom.Geom_TrimmedCurve;
import de.cadoculus.occjfx.occt.gp.*;
import de.cadoculus.occjfx.occt.gprop.GProp_GProps;
import de.cadoculus.occjfx.occt.ifselect.IFSelect_ReturnStatus;
import de.cadoculus.occjfx.occt.standard.Standard_Transient;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_Reader;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_StepModelType;
import de.cadoculus.occjfx.occt.stepcontrol.STEPControl_Writer;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topexp.TopExp_Explorer;
import de.cadoculus.occjfx.occt.topods.TopoDS;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.runtime.OcctException;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BindingTest {

    @BeforeAll
    static void verifyBinding() {
        OcctLibrary.verify();
    }

    static double volume(TopoDS_Shape s) {
        try (GProp_GProps props = new GProp_GProps()) {
            BRepGProp.volumeProperties(s, props);
            return props.mass();
        }
    }

    @Test
    void valueClassesAndOutParameters() {
        gp_Pnt p = new gp_Pnt(1, 2, 3);
        assertEquals(2.0, p.y());
        assertEquals(5.0, p.distance(new gp_Pnt(4, 6, 3)), 1e-12);
        double[] x = {0}, y = {0}, z = {0};
        p.coord(x, y, z);
        assertArrayEquals(new double[]{1, 2, 3}, new double[]{x[0], y[0], z[0]});
        gp_Pnt q = p.translated(new gp_Vec(1, 1, 1));
        assertEquals(4.0, q.z(), 1e-12);
        gp_Trsf t = new gp_Trsf();
        t.setTranslation(new gp_Vec(10, 0, 0));
        assertEquals(11.0, p.transformed(t).x(), 1e-12);
        assertEquals(1.0, gp.dz().z());
    }

    @Test
    void exceptionsBecomeJavaExceptions() {
        OcctException e = assertThrows(OcctException.class, () -> new gp_Dir(0, 0, 0));
        assertEquals("Standard_ConstructionError", e.getOcctType());
        assertNotNull(new gp_Dir(0, 0, 1)); // the error state was cleared
    }

    @Test
    void primitivesAndBooleans() {
        TopoDS_Shape box = new BRepPrimAPI_MakeBox(10, 20, 30).shape();
        assertEquals(TopAbs_ShapeEnum.TopAbs_SOLID, box.shapeType());
        assertEquals(6000, volume(box), 1e-6);

        gp_Ax2 axis = new gp_Ax2(new gp_Pnt(5, 10, -1), gp.dz());
        TopoDS_Shape cyl = new BRepPrimAPI_MakeCylinder(axis, 2, 40).shape();
        TopoDS_Shape cut = new BRepAlgoAPI_Cut(box, cyl).shape();
        assertEquals(6000 - Math.PI * 4 * 30, volume(cut), 1e-3);
        TopoDS_Shape fused = new BRepAlgoAPI_Fuse(box, cyl).shape();
        assertEquals(6000 + Math.PI * 4 * 10, volume(fused), 1e-3);
    }

    @Test
    void explorerAndFillets() {
        TopoDS_Shape box = new BRepPrimAPI_MakeBox(10, 10, 10).shape();
        BRepFilletAPI_MakeFillet fillet = new BRepFilletAPI_MakeFillet(box);
        int edges = 0;
        for (TopExp_Explorer ex = new TopExp_Explorer(box, TopAbs_ShapeEnum.TopAbs_EDGE); ex.more(); ex.next()) {
            TopoDS_Edge edge = TopoDS.edge(ex.current());
            fillet.add(1.0, edge);
            edges++;
        }
        assertEquals(24, edges); // each edge is visited once per adjacent face
        TopoDS_Shape rounded = fillet.shape();
        assertTrue(fillet.isDone());
        assertTrue(volume(rounded) < 1000 && volume(rounded) > 900);
    }

    @Test
    void handlesAndDowncasts() {
        GC_MakeSegment seg = new GC_MakeSegment(new gp_Pnt(0, 0, 0), new gp_Pnt(10, 0, 0));
        Geom_TrimmedCurve curve = seg.value();
        assertEquals(10.0, curve.lastParameter() - curve.firstParameter(), 1e-12);
        // handle passed as a base class parameter
        TopoDS_Edge edge = new BRepBuilderAPI_MakeEdge((Geom_Curve) curve).edge();
        TopoDS_Shape wire = new BRepBuilderAPI_MakeWire(edge).shape();
        assertEquals(TopAbs_ShapeEnum.TopAbs_WIRE, wire.shapeType());
        // C++ dynamic_cast through the reference counted base class
        Standard_Transient asBase = curve;
        assertNotNull(Geom_TrimmedCurve.downcast(asBase));
        assertNull(de.cadoculus.occjfx.occt.geom.Geom_Plane.downcast(asBase));
        assertTrue(curve.isKind("Geom_Curve"));
    }

    @Test
    void brepAndStepRoundTrip(@TempDir Path dir) {
        TopoDS_Shape box = new BRepPrimAPI_MakeBox(new gp_Pnt(-5, -5, -5), 10, 10, 10).shape();
        Path brep = dir.resolve("box.brep");
        assertTrue(BRepTools.write(box, brep.toString()));

        Path step = dir.resolve("box.step");
        STEPControl_Writer writer = new STEPControl_Writer();
        assertEquals(IFSelect_ReturnStatus.IFSelect_RetDone,
                writer.transfer(box, STEPControl_StepModelType.STEPControl_AsIs));
        assertEquals(IFSelect_ReturnStatus.IFSelect_RetDone, writer.write(step.toString()));

        STEPControl_Reader reader = new STEPControl_Reader();
        assertEquals(IFSelect_ReturnStatus.IFSelect_RetDone, reader.readFile(step.toString()));
        assertTrue(reader.transferRoots() > 0);
        TopoDS_Shape read = reader.oneShape();
        assertEquals(1000, volume(read), 1e-6);
    }

    @Test
    void explicitCloseReleasesNativeObject() {
        gp_Pnt p = new gp_Pnt(1, 1, 1);
        p.close();
        assertTrue(p.isClosed());
        assertThrows(IllegalStateException.class, p::x);
    }
}
