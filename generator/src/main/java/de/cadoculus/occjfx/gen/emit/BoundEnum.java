package de.cadoculus.occjfx.gen.emit;

import de.cadoculus.occjfx.gen.model.EnumDecl;

import java.util.ArrayList;
import java.util.List;

/** A bound enumeration (Java enum + C constants). */
public final class BoundEnum {

    /** One enumerator. */
    public static final class Constant {
        private final String name;
        private final long value;
        private final String doc;

        Constant(String name, long value, String doc) {
            this.name = name;
            this.value = value;
            this.doc = doc;
        }

        public String getName() { return name; }
        public long getValue() { return value; }
        public String getDoc() { return doc; }
        public String getJavadoc() { return DocText.javadoc(doc); }
    }

    private final EnumDecl decl;
    private final String javaPackage;
    private final String cName;
    private final List<Constant> constants = new ArrayList<>();
    BoundPackage pkg;

    BoundEnum(EnumDecl decl, String javaPackage, String cName) {
        this.decl = decl;
        this.javaPackage = javaPackage;
        this.cName = cName;
    }

    public EnumDecl getDecl() { return decl; }
    public String getName() { return decl.getName(); }
    public String getHeader() { return decl.getHeader(); }
    public String getCName() { return cName; }
    public String getJavaPackage() { return javaPackage; }
    public String getJavaQualifiedName() { return javaPackage + "." + decl.getName(); }
    public String getDoc() { return decl.getDoc(); }
    public String getJavadoc() { return DocText.javadoc(decl.getDoc()); }
    public String getCdoc() { return DocText.c(decl.getDoc()); }
    public List<Constant> getConstants() { return constants; }
    public BoundPackage getPkg() { return pkg; }
}
