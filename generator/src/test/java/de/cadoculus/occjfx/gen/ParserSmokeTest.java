package de.cadoculus.occjfx.gen;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.gen.clang.LibClang;
import de.cadoculus.occjfx.gen.emit.Binder;
import de.cadoculus.occjfx.gen.emit.Binding;
import de.cadoculus.occjfx.gen.emit.BoundClass;
import de.cadoculus.occjfx.gen.emit.BoundFunction;
import de.cadoculus.occjfx.gen.model.*;
import de.cadoculus.occjfx.gen.parse.HeaderParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Parses a few real OCCT headers (skipped when OCCT or libclang are not available). */
class ParserSmokeTest {

    static Path includeDir() {
        String b = System.getenv().getOrDefault("OCCT_BUILD_DIR", "../../occbuild");
        return Path.of(b, "include", "opencascade").toAbsolutePath().normalize();
    }

    static Path libclang() {
        String l = System.getenv("LIBCLANG_PATH");
        return Path.of(l != null ? l : "/usr/lib64/libclang.so.13");
    }

    @Test
    void parsesGpPntAndMakeBox() throws Exception {
        Path inc = includeDir();
        Assumptions.assumeTrue(Files.isDirectory(inc) && Files.exists(libclang()), "OCCT / libclang not found");
        LibClang clang = new LibClang(libclang());
        // OCCT forwarding headers point into the OCCT source tree: accept everything outside /usr
        HeaderParser p = new HeaderParser(clang, List.of(inc.toString(), inc.getParent().getParent().getParent().toString()));
        ApiModel m = p.parse(List.of("gp_Pnt.hxx", "BRepPrimAPI_MakeBox.hxx", "TopoDS_Shape.hxx", "Geom_Plane.hxx"),
                List.of("-I" + inc), Files.createTempDirectory("occjfx"));
        m.getDiagnostics().forEach(System.err::println);
        assertTrue(m.getDiagnostics().isEmpty(), "clang errors");

        ClassDecl pnt = m.classNamed("gp_Pnt");
        assertNotNull(pnt);
        assertTrue(pnt.getConstructors().stream().anyMatch(c -> c.getParams().size() == 3));
        MethodDecl x = pnt.getMethods().stream().filter(mm -> mm.getName().equals("X")).findFirst().orElseThrow();
        assertEquals(TypeRef.Kind.PRIMITIVE, x.getReturnType().getKind());
        assertEquals("double", x.getReturnType().getName());
        MethodDecl coord = pnt.getMethods().stream()
                .filter(mm -> mm.getName().equals("Coord") && mm.getParams().size() == 3).findFirst().orElseThrow();
        assertEquals(TypeRef.Indirection.REF, coord.getParams().get(0).getType().getIndirection());

        ClassDecl box = m.classNamed("BRepPrimAPI_MakeBox");
        assertEquals(List.of("BRepBuilderAPI_MakeShape"), box.getBases());
        MethodDecl build = box.getMethods().stream().filter(mm -> mm.getName().equals("Build")).findFirst().orElseThrow();
        assertTrue(build.getParams().getFirst().isHasDefault());

        ClassDecl plane = m.classNamed("Geom_Plane");
        assertTrue(m.derivesFrom("Geom_Plane", "Standard_Transient"));
        assertTrue(m.getEnums().containsKey("TopAbs_ShapeEnum"));

        Binding b = new Binder(m, Binder.selection(n -> n.equals("gp_Pnt") || n.startsWith("BRepPrimAPI_MakeBox")
                || n.startsWith("TopoDS_Shape") || n.equals("Geom_Plane"), e -> false), "x.y", "occjfx", "occ").bind();
        BoundClass bp = b.getClasses().stream().filter(c -> c.getName().equals("gp_Pnt")).findFirst().orElseThrow();
        for (BoundFunction f : bp.getMethods()) System.out.println(f.getCName() + " -> " + f.getJavaName());
        assertTrue(bp.isCopyable());
        BoundClass gplane = b.getClasses().stream().filter(c -> c.getName().equals("Geom_Plane")).findFirst().orElseThrow();
        assertTrue(gplane.isTransient());
        b.getSkipped().stream().limit(30).forEach(s -> System.out.println("skip " + s));
    }
}
