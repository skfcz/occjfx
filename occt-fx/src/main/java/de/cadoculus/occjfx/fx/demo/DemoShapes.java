package de.cadoculus.occjfx.fx.demo;

import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Cut;
import de.cadoculus.occjfx.occt.brepalgoapi.BRepAlgoAPI_Fuse;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeEdge;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeFace;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_MakeWire;
import de.cadoculus.occjfx.occt.brepbuilderapi.BRepBuilderAPI_Transform;
import de.cadoculus.occjfx.occt.brepfilletapi.BRepFilletAPI_MakeFillet;
import de.cadoculus.occjfx.occt.brepprimapi.*;
import de.cadoculus.occjfx.occt.gc.GC_MakeArcOfCircle;
import de.cadoculus.occjfx.occt.gc.GC_MakeSegment;
import de.cadoculus.occjfx.occt.geom.Geom_Curve;
import de.cadoculus.occjfx.occt.brep.BRep_Tool;
import de.cadoculus.occjfx.occt.topexp.TopExp;
import de.cadoculus.occjfx.occt.gp.*;
import de.cadoculus.occjfx.occt.topabs.TopAbs_ShapeEnum;
import de.cadoculus.occjfx.occt.topexp.TopExp_Explorer;
import de.cadoculus.occjfx.occt.topods.TopoDS;
import de.cadoculus.occjfx.occt.topods.TopoDS_Edge;
import de.cadoculus.occjfx.occt.topods.TopoDS_Face;
import de.cadoculus.occjfx.occt.topods.TopoDS_Shape;
import de.cadoculus.occjfx.occt.topods.TopoDS_Wire;

/** Demo models, built with the generated Java binding only. */
public final class DemoShapes {

    private DemoShapes() {
    }

    /**
     * The body of the classic OCCT tutorial bottle: profile from arcs and segments, mirrored,
     * extruded, all edges filleted and fused with a cylindrical neck.
     */
    public static TopoDS_Shape bottle(double width, double height, double thickness) {
        TopoDS_Face face = new BRepBuilderAPI_MakeFace(bottleProfile(width, thickness)).face();

        TopoDS_Shape body = new BRepPrimAPI_MakePrism(face, new gp_Vec(0, 0, height)).shape();

        BRepFilletAPI_MakeFillet fillet = new BRepFilletAPI_MakeFillet(body);
        for (TopExp_Explorer ex = new TopExp_Explorer(body, TopAbs_ShapeEnum.TopAbs_EDGE); ex.more(); ex.next()) {
            fillet.add(thickness / 12, TopoDS.edge(ex.current()));
        }
        body = fillet.shape();

        gp_Ax2 neckAxis = new gp_Ax2(new gp_Pnt(0, 0, height), gp.dz());
        TopoDS_Shape neck = new BRepPrimAPI_MakeCylinder(neckAxis, thickness / 4, height / 10).shape();
        return new BRepAlgoAPI_Fuse(body, neck).shape();
    }

    /**
     * The closed profile of the bottle in the XY plane: two arcs and four segments, i.e. a wire
     * with six edges.
     */
    public static TopoDS_Wire bottleProfile(double width, double thickness) {
        gp_Pnt p1 = new gp_Pnt(-width / 2, 0, 0);
        gp_Pnt p2 = new gp_Pnt(-width / 2, -thickness / 4, 0);
        gp_Pnt p3 = new gp_Pnt(0, -thickness / 2, 0);
        gp_Pnt p4 = new gp_Pnt(width / 2, -thickness / 4, 0);
        gp_Pnt p5 = new gp_Pnt(width / 2, 0, 0);

        Geom_Curve arc = new GC_MakeArcOfCircle(p2, p3, p4).value();
        Geom_Curve seg1 = new GC_MakeSegment(p1, p2).value();
        Geom_Curve seg2 = new GC_MakeSegment(p4, p5).value();

        TopoDS_Edge e1 = new BRepBuilderAPI_MakeEdge(seg1).edge();
        TopoDS_Edge e2 = new BRepBuilderAPI_MakeEdge(arc).edge();
        TopoDS_Edge e3 = new BRepBuilderAPI_MakeEdge(seg2).edge();
        TopoDS_Wire halfProfile = new BRepBuilderAPI_MakeWire(e1, e2, e3).wire();

        gp_Trsf mirror = new gp_Trsf();
        mirror.setMirror(gp.ox());
        TopoDS_Wire mirrored = TopoDS.wire(new BRepBuilderAPI_Transform(halfProfile, mirror).shape());

        BRepBuilderAPI_MakeWire profile = new BRepBuilderAPI_MakeWire();
        profile.add(halfProfile);
        profile.add(mirrored);
        return profile.wire();
    }

    /** First and last point of an edge. */
    public static gp_Pnt[] endPoints(TopoDS_Shape edge) {
        TopoDS_Edge e = TopoDS.edge(edge);
        return new gp_Pnt[]{BRep_Tool.pnt(TopExp.firstVertex(e)), BRep_Tool.pnt(TopExp.lastVertex(e))};
    }

    /** A copy of a shape scaled about the origin and moved along z. */
    public static TopoDS_Shape scaledAndLifted(TopoDS_Shape shape, double scale, double dz) {
        gp_Trsf t = new gp_Trsf();
        t.setScale(new gp_Pnt(0, 0, 0), scale);
        TopoDS_Shape scaled = new BRepBuilderAPI_Transform(shape, t).shape();
        gp_Trsf lift = new gp_Trsf();
        lift.setTranslation(new gp_Vec(0, 0, dz));
        return new BRepBuilderAPI_Transform(scaled, lift).shape();
    }

    /** A filleted block with a bore and a pocket: primitives, booleans and fillets. */
    public static TopoDS_Shape bracket() {
        TopoDS_Shape block = new BRepPrimAPI_MakeBox(new gp_Pnt(-40, -25, 0), 80, 50, 20).shape();
        BRepFilletAPI_MakeFillet fillet = new BRepFilletAPI_MakeFillet(block);
        for (TopExp_Explorer ex = new TopExp_Explorer(block, TopAbs_ShapeEnum.TopAbs_EDGE); ex.more(); ex.next()) {
            TopoDS_Edge edge = TopoDS.edge(ex.current());
            fillet.add(4, edge);
        }
        TopoDS_Shape rounded = fillet.shape();
        TopoDS_Shape bore = new BRepPrimAPI_MakeCylinder(new gp_Ax2(new gp_Pnt(-20, 0, -1), gp.dz()), 9, 30).shape();
        TopoDS_Shape boss = new BRepPrimAPI_MakeCylinder(new gp_Ax2(new gp_Pnt(20, 0, 0), gp.dz()), 14, 38).shape();
        TopoDS_Shape bossBore = new BRepPrimAPI_MakeCylinder(new gp_Ax2(new gp_Pnt(20, 0, -1), gp.dz()), 7, 50).shape();
        TopoDS_Shape s = new BRepAlgoAPI_Fuse(rounded, boss).shape();
        s = new BRepAlgoAPI_Cut(s, bore).shape();
        return new BRepAlgoAPI_Cut(s, bossBore).shape();
    }

    /** A few primitives side by side. */
    public static TopoDS_Shape[] primitives() {
        return new TopoDS_Shape[]{
                new BRepPrimAPI_MakeBox(new gp_Pnt(-60, -10, 0), 20, 20, 20).shape(),
                new BRepPrimAPI_MakeCylinder(new gp_Ax2(new gp_Pnt(-20, 0, 0), gp.dz()), 10, 25).shape(),
                new BRepPrimAPI_MakeSphere(new gp_Pnt(15, 0, 10), 12).shape(),
                new BRepPrimAPI_MakeCone(new gp_Ax2(new gp_Pnt(50, 0, 0), gp.dz()), 12, 3, 25).shape(),
                new BRepPrimAPI_MakeTorus(new gp_Ax2(new gp_Pnt(90, 0, 10), gp.dz()), 14, 4).shape()};
    }
}
