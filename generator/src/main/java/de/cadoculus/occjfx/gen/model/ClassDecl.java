package de.cadoculus.occjfx.gen.model;

import java.util.ArrayList;
import java.util.List;

/** A C++ class or struct defined in a parsed header. */
public final class ClassDecl {
    private final String name;
    private final String header;
    private final String doc;
    private final boolean struct;
    private boolean isAbstract;
    /** Public, non-virtual base classes in declaration order. */
    private final List<String> bases = new ArrayList<>();
    /** Public virtual base classes. */
    private final List<String> virtualBases = new ArrayList<>();
    /** Record types of data members (used to derive copyability). */
    private final List<String> fieldTypes = new ArrayList<>();
    private boolean hasReferenceField;
    private final List<MethodDecl> constructors = new ArrayList<>();
    private final List<MethodDecl> methods = new ArrayList<>();
    private boolean anyConstructorDeclared;
    private boolean deletedCopyConstructor;
    private boolean declaresMove;
    private boolean declaresCopy;
    private boolean destructorPublic = true;
    private boolean deprecated;
    private boolean namespace;

    public ClassDecl(String name, String header, String doc, boolean struct) {
        this.name = name;
        this.header = header;
        this.doc = doc;
        this.struct = struct;
    }

    public String getName() { return name; }
    public String getHeader() { return header; }
    public String getDoc() { return doc; }
    public boolean isStruct() { return struct; }
    public boolean isAbstract() { return isAbstract; }
    public void setAbstract(boolean a) { isAbstract = a; }
    public List<String> getBases() { return bases; }
    public List<String> getVirtualBases() { return virtualBases; }
    public List<String> getFieldTypes() { return fieldTypes; }
    public boolean isHasReferenceField() { return hasReferenceField; }
    public void setHasReferenceField(boolean b) { hasReferenceField = b; }
    public List<MethodDecl> getConstructors() { return constructors; }
    public List<MethodDecl> getMethods() { return methods; }
    public boolean isAnyConstructorDeclared() { return anyConstructorDeclared; }
    public void setAnyConstructorDeclared(boolean b) { anyConstructorDeclared = b; }
    public boolean isDeletedCopyConstructor() { return deletedCopyConstructor; }
    public void setDeletedCopyConstructor(boolean b) { deletedCopyConstructor = b; }
    public boolean isDeclaresMove() { return declaresMove; }
    public void setDeclaresMove(boolean b) { declaresMove = b; }
    public boolean isDeclaresCopy() { return declaresCopy; }
    public void setDeclaresCopy(boolean b) { declaresCopy = b; }
    public boolean isDestructorPublic() { return destructorPublic; }
    public void setDestructorPublic(boolean b) { destructorPublic = b; }
    public boolean isDeprecated() { return deprecated; }
    public void setDeprecated(boolean b) { deprecated = b; }
    /** A C++ namespace with free functions, bound like a class with static methods only. */
    public boolean isNamespace() { return namespace; }
    public void setNamespace(boolean b) { namespace = b; }

    /** OCCT package name: the prefix before the first underscore (or the whole name). */
    public String getPackageName() {
        int i = name.indexOf('_');
        return i > 0 ? name.substring(0, i) : name;
    }
}
