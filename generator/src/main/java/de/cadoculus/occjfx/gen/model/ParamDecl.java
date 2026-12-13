package de.cadoculus.occjfx.gen.model;

/** A parameter of a constructor or method. */
public final class ParamDecl {
    private final String name;
    private final TypeRef type;
    private final boolean hasDefault;

    public ParamDecl(String name, TypeRef type, boolean hasDefault) {
        this.name = name;
        this.type = type;
        this.hasDefault = hasDefault;
    }

    public String getName() { return name; }
    public TypeRef getType() { return type; }
    public boolean isHasDefault() { return hasDefault; }
}
