package de.cadoculus.occjfx.gen.emit;

import java.util.List;

/** One exported C function and the Java method or constructor calling it. */
public final class BoundFunction {

    public enum Kind { CONSTRUCTOR, METHOD, STATIC }

    private final Kind kind;
    private final BoundClass owner;
    private final String cppName;
    private final String cName;
    private final String handleName;
    private final String javaName;
    private final List<BoundParam> params;
    private final BoundType returnType;
    private final boolean constMethod;
    private final boolean deprecated;
    private final String doc;
    private final String cppSignature;

    BoundFunction(Kind kind, BoundClass owner, String cppName, String cName, String handleName, String javaName,
                  List<BoundParam> params, BoundType returnType, boolean constMethod, boolean deprecated,
                  String doc, String cppSignature) {
        this.kind = kind;
        this.owner = owner;
        this.cppName = cppName;
        this.cName = cName;
        this.handleName = handleName;
        this.javaName = javaName;
        this.params = List.copyOf(params);
        this.returnType = returnType;
        this.constMethod = constMethod;
        this.deprecated = deprecated;
        this.doc = doc;
        this.cppSignature = cppSignature;
    }

    public Kind getKind() { return kind; }
    public String getKindName() { return kind.name(); }
    public boolean isConstructor() { return kind == Kind.CONSTRUCTOR; }
    public boolean isStatic() { return kind == Kind.STATIC; }
    public boolean isInstance() { return kind == Kind.METHOD; }
    public BoundClass getOwner() { return owner; }
    public String getCppName() { return cppName; }
    public String getCName() { return cName; }
    public String getHandleName() { return handleName; }
    public String getJavaName() { return javaName; }
    public List<BoundParam> getParams() { return params; }
    public BoundType getReturnType() { return returnType; }
    public boolean isConstMethod() { return constMethod; }
    public boolean isDeprecated() { return deprecated; }
    public String getDoc() { return doc; }
    public String getJavadoc() { return DocText.javadoc(doc); }
    public String getCdoc() { return DocText.c(doc); }
    public String getCppSignature() { return cppSignature; }

    /** True if any parameter needs a temporary native allocation in Java. */
    public boolean isNeedsArena() {
        for (BoundParam p : params) {
            switch (p.getType().getCategory()) {
                case PRIM_OUT, CSTRING, ASCII_STRING, EXTENDED_STRING -> {
                    return true;
                }
                default -> {
                }
            }
        }
        return false;
    }

    /** Java signature key used for overload de-duplication. */
    String javaSignatureKey() {
        StringBuilder sb = new StringBuilder(kind == Kind.CONSTRUCTOR ? "<init>" : javaName).append('(');
        for (BoundParam p : params) sb.append(p.getType().getJavaType()).append(',');
        return sb.append(')').toString();
    }
}
