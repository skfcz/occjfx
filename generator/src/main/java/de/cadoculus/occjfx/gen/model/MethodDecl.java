package de.cadoculus.occjfx.gen.model;

import java.util.List;

/** A public constructor or method of a class, as declared in the header. */
public final class MethodDecl {

    public enum Kind { CONSTRUCTOR, METHOD }

    private final Kind kind;
    private final String name;
    private final TypeRef returnType;
    private final List<ParamDecl> params;
    private final boolean isStatic;
    private final boolean isConst;
    private final boolean isVirtual;
    private final boolean isPureVirtual;
    private final boolean deprecated;
    private final boolean copyConstructor;
    private final String doc;
    private final String usr;

    public MethodDecl(Kind kind, String name, TypeRef returnType, List<ParamDecl> params, boolean isStatic,
                      boolean isConst, boolean isVirtual, boolean isPureVirtual, boolean deprecated,
                      boolean copyConstructor, String doc, String usr) {
        this.kind = kind;
        this.name = name;
        this.returnType = returnType;
        this.params = List.copyOf(params);
        this.isStatic = isStatic;
        this.isConst = isConst;
        this.isVirtual = isVirtual;
        this.isPureVirtual = isPureVirtual;
        this.deprecated = deprecated;
        this.copyConstructor = copyConstructor;
        this.doc = doc;
        this.usr = usr;
    }

    public Kind getKind() { return kind; }
    public String getName() { return name; }
    public TypeRef getReturnType() { return returnType; }
    public List<ParamDecl> getParams() { return params; }
    public boolean isStatic() { return isStatic; }
    public boolean isConst() { return isConst; }
    public boolean isVirtual() { return isVirtual; }
    public boolean isPureVirtual() { return isPureVirtual; }
    public boolean isDeprecated() { return deprecated; }
    public boolean isCopyConstructor() { return copyConstructor; }
    public String getDoc() { return doc; }
    public String getUsr() { return usr; }

    /** Number of leading parameters without default value. */
    public int requiredParamCount() {
        int n = params.size();
        while (n > 0 && params.get(n - 1).isHasDefault()) n--;
        return n;
    }

    /** Human readable C++ signature, used in reports and comments. */
    public String signature() {
        StringBuilder sb = new StringBuilder();
        if (kind == Kind.METHOD) sb.append(returnType.getSpelling()).append(' ');
        sb.append(name).append('(');
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(params.get(i).getType().getSpelling()).append(' ').append(params.get(i).getName());
            if (params.get(i).isHasDefault()) sb.append(" = ...");
        }
        sb.append(')');
        if (isConst) sb.append(" const");
        return sb.toString();
    }
}
