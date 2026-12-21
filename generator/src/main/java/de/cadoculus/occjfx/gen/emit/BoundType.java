package de.cadoculus.occjfx.gen.emit;

import de.cadoculus.occjfx.gen.model.TypeRef;

/**
 * A type as seen by the binding: how it is declared in the C layer, how it is converted to and
 * from C++ and which Java type / FFM layout represents it. The templates decide on the actual
 * code from {@link #getCategory()}; this class only supplies names.
 */
public final class BoundType {

    public enum Category {
        /** no value */
        VOID,
        /** primitive passed by value */
        PRIM,
        /** non-const reference to a primitive: in/out parameter, Java array of length 1 */
        PRIM_OUT,
        /** enumeration, passed as int32_t */
        ENUM,
        /** bound class, passed as opaque pointer */
        CLASS,
        /** occ::handle of a bound transient class, passed as raw pointer */
        HANDLE,
        /** const char* */
        CSTRING,
        /** TCollection_AsciiString, passed as const char* (returned as malloc'd char*) */
        ASCII_STRING,
        /** TCollection_ExtendedString (UTF-16), passed as UTF-8 const char* (returned as malloc'd char*) */
        EXTENDED_STRING
    }

    /** Ownership of a returned object. */
    public enum Ownership {
        /** not an object */
        NONE,
        /** a new heap copy (or new reference for transient objects) owned by Java */
        OWNED,
        /** a pointer into an object owned by someone else (kept alive via the Java parent) */
        BORROWED
    }

    private final Category category;
    private final TypeRef ref;
    private final String cppType;
    private final String cType;
    private final String javaType;
    private final String javaRaw;
    private final String ffmLayout;
    private final BoundClass target;
    private final BoundEnum enumTarget;
    private Ownership ownership = Ownership.NONE;

    BoundType(Category category, TypeRef ref, String cppType, String cType, String javaType, String javaRaw,
              String ffmLayout, BoundClass target, BoundEnum enumTarget) {
        this.category = category;
        this.ref = ref;
        this.cppType = cppType;
        this.cType = cType;
        this.javaType = javaType;
        this.javaRaw = javaRaw;
        this.ffmLayout = ffmLayout;
        this.target = target;
        this.enumTarget = enumTarget;
    }

    BoundType withOwnership(Ownership o) {
        BoundType t = new BoundType(category, ref, cppType, cType, javaType, javaRaw, ffmLayout, target, enumTarget);
        t.ownership = o;
        return t;
    }

    public Category getCategory() { return category; }
    public String getCategoryName() { return category.name(); }
    public TypeRef getRef() { return ref; }
    /** C++ type: primitive spelling, enum name or class name. */
    public String getCppType() { return cppType; }
    /** C declaration type, e.g. {@code double}, {@code const occ_gp_Pnt*}. */
    public String getCType() { return cType; }
    /** Java API type, e.g. {@code double}, {@code gp_Pnt}, {@code double[]}. */
    public String getJavaType() { return javaType; }
    /** Java type of the raw FFM value, e.g. {@code double}, {@code MemorySegment}. */
    public String getJavaRaw() { return javaRaw; }
    /** FFM value layout constant, e.g. {@code JAVA_DOUBLE}. */
    public String getFfmLayout() { return ffmLayout; }
    public BoundClass getTarget() { return target; }
    public BoundEnum getEnumTarget() { return enumTarget; }
    public Ownership getOwnership() { return ownership; }
    public String getOwnershipName() { return ownership.name(); }
    public String getIndirection() { return ref == null ? "VALUE" : ref.getIndirection().name(); }

    /** For CLASS parameters: may Java pass null? (pointers yes, references no) */
    public boolean isNullable() {
        if (category == Category.HANDLE || category == Category.CSTRING) return true;
        if (category != Category.CLASS || ref == null) return false;
        return ref.getIndirection() == TypeRef.Indirection.PTR || ref.getIndirection() == TypeRef.Indirection.CONST_PTR;
    }

    /** For CLASS parameters: is the C pointer const? */
    public boolean isConstPointer() {
        if (ref == null) return false;
        return switch (ref.getIndirection()) {
            case VALUE, CONST_REF, CONST_PTR -> true;
            default -> false;
        };
    }

    public boolean isVoid() { return category == Category.VOID; }
}
