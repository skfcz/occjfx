package de.cadoculus.occjfx.gen.model;

/**
 * A C++ type as it appears in a method signature, reduced to what a binding needs to know.
 */
public final class TypeRef {

    /** Fundamental category of the (de-referenced, canonical) type. */
    public enum Kind {
        VOID, PRIMITIVE, ENUM, CLASS, HANDLE, CSTRING, ASCII_STRING, EXTENDED_STRING, UNSUPPORTED
    }

    /** How the type is passed: by value, by (const) reference or by (const) pointer. */
    public enum Indirection {
        VALUE, CONST_REF, REF, PTR, CONST_PTR
    }

    private final Kind kind;
    private final Indirection indirection;
    /** For PRIMITIVE the canonical C++ type (e.g. "double"); for ENUM/CLASS/HANDLE the declaration name. */
    private final String name;
    /** The type as written in the header (e.g. "const occ::handle<Geom_Surface>&"). */
    private final String spelling;
    /** Why the type cannot be bound (UNSUPPORTED only). */
    private final String reason;

    public TypeRef(Kind kind, Indirection indirection, String name, String spelling, String reason) {
        this.kind = kind;
        this.indirection = indirection;
        this.name = name;
        this.spelling = spelling;
        this.reason = reason;
    }

    public static TypeRef unsupported(String spelling, String reason) {
        return new TypeRef(Kind.UNSUPPORTED, Indirection.VALUE, null, spelling, reason);
    }

    public Kind getKind() { return kind; }
    public Indirection getIndirection() { return indirection; }
    public String getName() { return name; }
    public String getSpelling() { return spelling; }
    public String getReason() { return reason; }

    public boolean isConstRefOrValue() {
        return indirection == Indirection.VALUE || indirection == Indirection.CONST_REF;
    }

    @Override
    public String toString() {
        return kind + "/" + indirection + (name != null ? "(" + name + ")" : "") + " '" + spelling + "'";
    }
}
