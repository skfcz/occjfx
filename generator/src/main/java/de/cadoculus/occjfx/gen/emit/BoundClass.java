package de.cadoculus.occjfx.gen.emit;

import de.cadoculus.occjfx.gen.model.ClassDecl;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** A bound C++ class: an opaque C handle type, C functions and a Java wrapper class. */
public final class BoundClass {
    private final ClassDecl decl;
    private final String cName;
    private final String javaPackage;
    BoundClass javaBase;
    boolean transientClass;
    boolean deletable;
    boolean copyable;
    boolean downcastable;
    BoundPackage pkg;
    final List<BoundFunction> constructors = new ArrayList<>();
    final List<BoundFunction> methods = new ArrayList<>();
    final Set<String> javaImports = new TreeSet<>();

    BoundClass(ClassDecl decl, String cName, String javaPackage) {
        this.decl = decl;
        this.cName = cName;
        this.javaPackage = javaPackage;
    }

    public ClassDecl getDecl() { return decl; }
    public String getName() { return decl.getName(); }
    public String getHeader() { return decl.getHeader(); }
    /** Opaque C type name, e.g. {@code occ_gp_Pnt}. */
    public String getCName() { return cName; }
    public String getJavaPackage() { return javaPackage; }
    public String getJavaQualifiedName() { return javaPackage + "." + decl.getName(); }
    public BoundClass getJavaBase() { return javaBase; }
    /** Derived from Standard_Transient: reference counted, managed with occ::handle. */
    public boolean isTransient() { return transientClass; }
    /** Has a public destructor: Java may own instances. */
    public boolean isDeletable() { return deletable; }
    public boolean isCopyable() { return copyable; }
    /** Has a {@code downcast} function (transient classes, needs Standard_Transient bound). */
    public boolean isDowncastable() { return downcastable; }
    public boolean isAbstract() { return decl.isAbstract(); }
    public boolean isDeprecated() { return decl.isDeprecated(); }
    public String getDoc() { return decl.getDoc(); }
    public String getJavadoc() { return DocText.javadoc(decl.getDoc()); }
    public String getCdoc() { return DocText.c(decl.getDoc()); }
    public BoundPackage getPkg() { return pkg; }
    public List<BoundFunction> getConstructors() { return constructors; }
    public List<BoundFunction> getMethods() { return methods; }
    public Set<String> getJavaImports() { return javaImports; }

    /** Is {@code other} this class or one of its Java ancestors? */
    boolean isJavaSubclassOf(BoundClass other) {
        for (BoundClass c = this; c != null; c = c.javaBase) if (c == other) return true;
        return false;
    }
}
