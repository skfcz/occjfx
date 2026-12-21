package de.cadoculus.occjfx.gen.parse;

import de.cadoculus.occjfx.gen.clang.LibClang;
import de.cadoculus.occjfx.gen.model.*;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static de.cadoculus.occjfx.gen.clang.LibClang.*;

/**
 * Parses C++ headers with libclang and builds the language independent {@link ApiModel}.
 * <p>
 * All headers are included into one synthetic translation unit, which is parsed with function
 * bodies skipped. Only declarations located below one of the configured source roots end up in
 * the model; everything else (std library, system headers) is ignored.
 */
public final class HeaderParser {

    private final LibClang clang;
    private final List<String> sourceRoots;
    private final ApiModel model = new ApiModel();

    public HeaderParser(LibClang clang, List<String> sourceRoots) {
        this.clang = clang;
        this.sourceRoots = sourceRoots;
    }

    /**
     * @param headers   header names to include, e.g. {@code gp_Pnt.hxx}
     * @param clangArgs complete clang command line arguments (include paths, defines, std)
     */
    public ApiModel parse(List<String> headers, List<String> clangArgs, Path workDir) throws IOException {
        Files.createDirectories(workDir);
        Path umbrella = workDir.resolve("occjfx_umbrella.cpp");
        StringBuilder sb = new StringBuilder("// generated: all headers parsed by the occjfx generator\n");
        for (String h : headers) sb.append("#include <").append(h).append(">\n");
        Files.writeString(umbrella, sb.toString());

        List<String> args = new ArrayList<>(List.of("-x", "c++", "-std=c++17", "-fparse-all-comments",
                "-Wno-everything"));
        args.addAll(clangArgs);
        if (args.stream().noneMatch(a -> a.startsWith("-resource-dir"))) {
            // libclang loaded into a foreign process cannot locate its builtin headers (stddef.h...)
            String rd = clangResourceDir();
            if (rd != null) {
                args.add("-resource-dir");
                args.add(rd);
            }
        }

        MemorySegment index = clang.createIndex();
        MemorySegment tu = clang.parse(index, umbrella.toString(), args,
                CXTranslationUnit_SkipFunctionBodies | CXTranslationUnit_KeepGoing);
        if (tu.equals(MemorySegment.NULL)) {
            clang.disposeIndex(index);
            throw new IOException("libclang failed to parse " + umbrella + " with " + args);
        }
        try {
            int errors = 0;
            for (LibClang.Diagnostic d : clang.diagnostics(tu)) {
                if (d.isError()) {
                    errors++;
                    model.getDiagnostics().add(d.message());
                }
            }
            if (errors > 0) {
                System.err.println("[occjfx] clang reported " + errors + " error(s), first: "
                        + model.getDiagnostics().getFirst());
            }
            MemorySegment root = clang.translationUnitCursor(tu);
            clang.visitChildren(root, (c, parent) -> {
                visitTopLevel(c);
                return CXChildVisit_Continue;
            });
        } finally {
            clang.disposeTranslationUnit(tu);
            clang.disposeIndex(index);
        }
        return model;
    }

    /** Asks the clang driver for its resource directory (null if clang is not on the PATH). */
    static String clangResourceDir() {
        String env = System.getenv("CLANG_RESOURCE_DIR");
        if (env != null && !env.isBlank()) return env;
        try {
            Process p = new ProcessBuilder("clang", "-print-resource-dir").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            return p.waitFor() == 0 && !out.isEmpty() && Files.isDirectory(Path.of(out)) ? out : null;
        } catch (IOException | InterruptedException e) {
            return null;
        }
    }

    private boolean inSourceRoots(String file) {
        if (file.isEmpty()) return false;
        for (String r : sourceRoots) if (file.startsWith(r)) return true;
        return false;
    }

    private void visitTopLevel(MemorySegment c) {
        int kind = clang.kind(c);
        if (kind == CXCursor_Namespace) {
            visitNamespace(c);
            return;
        }
        if (kind != CXCursor_ClassDecl && kind != CXCursor_StructDecl && kind != CXCursor_EnumDecl) {
            return;
        }
        if (!clang.isDefinition(c) || clang.isAnonymous(c)) return;
        String name = clang.spelling(c);
        if (name.isEmpty()) return;
        LibClang.Location loc = clang.location(c);
        if (!inSourceRoots(loc.file())) return;
        String header = Path.of(loc.file()).getFileName().toString();
        if (kind == CXCursor_EnumDecl) {
            if (!model.getEnums().containsKey(name)) model.getEnums().put(name, parseEnum(c, name, header));
        } else if (!model.getClasses().containsKey(name)) {
            model.getClasses().put(name, parseClass(c, name, header, kind == CXCursor_StructDecl));
        }
    }

    /** Free functions of a global namespace become static methods of a pseudo class. */
    private void visitNamespace(MemorySegment ns) {
        String name = clang.spelling(ns);
        if (name.isEmpty() || name.equals("std") || name.startsWith("__")) return;
        LibClang.Location loc = clang.location(ns);
        if (!inSourceRoots(loc.file())) return;
        ClassDecl existing = model.getClasses().get(name);
        if (existing != null && !existing.isNamespace()) return;
        for (MemorySegment f : clang.children(ns)) {
            if (clang.kind(f) != CXCursor_FunctionDecl) continue;
            String fname = clang.spelling(f);
            if (fname.startsWith("operator")) continue;
            if (existing == null) {
                existing = new ClassDecl(name, Path.of(loc.file()).getFileName().toString(),
                        CommentCleaner.clean(clang.rawComment(ns)), false);
                existing.setNamespace(true);
                existing.setDestructorPublic(false);
                model.getClasses().put(name, existing);
            }
            if (clang.isDeleted(f)) continue;
            // functions may be declared repeatedly (declaration + inline definition): keep one
            String usr = clang.usr(f);
            if (existing.getMethods().stream().anyMatch(m -> m.getUsr().equals(usr))) continue;
            existing.getMethods().add(parseFunction(f, MethodDecl.Kind.METHOD, false, true));
        }
    }

    // ---- enums ---------------------------------------------------------------------------------

    private EnumDecl parseEnum(MemorySegment c, String name, String header) {
        EnumDecl e = new EnumDecl(name, header, CommentCleaner.clean(clang.rawComment(c)));
        for (MemorySegment k : clang.children(c)) {
            if (clang.kind(k) == CXCursor_EnumConstantDecl) {
                e.getConstants().add(new EnumDecl.Constant(clang.spelling(k), clang.enumConstantValue(k),
                        CommentCleaner.clean(clang.rawComment(k))));
            }
        }
        return e;
    }

    // ---- classes -------------------------------------------------------------------------------

    private ClassDecl parseClass(MemorySegment c, String name, String header, boolean struct) {
        ClassDecl cls = new ClassDecl(name, header, CommentCleaner.clean(clang.rawComment(c)), struct);
        cls.setAbstract(clang.isAbstract(c));
        cls.setDeprecated(clang.availability(c) == CXAvailability_Deprecated);
        for (MemorySegment m : clang.children(c)) {
            int kind = clang.kind(m);
            switch (kind) {
                case CXCursor_CXXBaseSpecifier -> {
                    if (clang.access(m) != CX_CXXPublic) break;
                    String base = recordName(clang.cursorType(m));
                    if (base == null) break;
                    if (clang.isVirtualBase(m)) cls.getVirtualBases().add(base); else cls.getBases().add(base);
                }
                case CXCursor_Constructor -> {
                    cls.setAnyConstructorDeclared(true);
                    boolean deleted = clang.isDeleted(m);
                    boolean copy = clang.isCopyConstructor(m);
                    boolean move = clang.isMoveConstructor(m);
                    if (copy) {
                        cls.setDeclaresCopy(true);
                        if (deleted || clang.access(m) != CX_CXXPublic) cls.setDeletedCopyConstructor(true);
                    }
                    if (move) cls.setDeclaresMove(true);
                    if (move || deleted || clang.access(m) != CX_CXXPublic) break;
                    cls.getConstructors().add(parseFunction(m, MethodDecl.Kind.CONSTRUCTOR, copy, false));
                }
                case CXCursor_Destructor ->
                        cls.setDestructorPublic(clang.access(m) == CX_CXXPublic && !clang.isDeleted(m));
                case CXCursor_CXXMethod -> {
                    String mname = clang.spelling(m);
                    if (mname.equals("operator=")) {
                        if (clang.numArguments(m) == 1
                                && clang.typeKind(clang.cursorType(clang.argument(m, 0))) == CXType_RValueReference) {
                            cls.setDeclaresMove(true);
                        } else {
                            if (clang.isDeleted(m)) cls.setDeletedCopyConstructor(true);
                        }
                        break;
                    }
                    if (mname.startsWith("operator")) break;
                    if (clang.access(m) != CX_CXXPublic || clang.isDeleted(m)) break;
                    cls.getMethods().add(parseFunction(m, MethodDecl.Kind.METHOD, false, false));
                }
                case CXCursor_FieldDecl -> {
                    MemorySegment t = clang.canonical(clang.cursorType(m));
                    int tk = clang.typeKind(t);
                    if (tk == CXType_LValueReference || tk == CXType_RValueReference) {
                        cls.setHasReferenceField(true);
                    } else {
                        if (tk == CXType_ConstantArray) t = clang.canonical(clang.arrayElementType(t));
                        if (clang.typeKind(t) == CXType_Record) {
                            String fn = recordName(t);
                            if (fn != null) cls.getFieldTypes().add(fn);
                        }
                    }
                }
                default -> {
                }
            }
        }
        return cls;
    }

    /** Name of a global, non template record type, or {@code null}. */
    private String recordName(MemorySegment type) {
        MemorySegment can = clang.canonical(type);
        if (clang.typeKind(can) != CXType_Record) return null;
        MemorySegment decl = clang.typeDeclaration(can);
        if (clang.numTemplateArguments(can) > 0) {
            // template instance: keep its spelling so that "derives from" queries still work
            return clang.typeSpelling(can);
        }
        return clang.spelling(decl);
    }

    private MethodDecl parseFunction(MemorySegment m, MethodDecl.Kind kind, boolean copyCtor, boolean freeFunction) {
        String name = clang.spelling(m);
        TypeRef ret = kind == MethodDecl.Kind.CONSTRUCTOR
                ? new TypeRef(TypeRef.Kind.VOID, TypeRef.Indirection.VALUE, null, "void", null)
                : resolve(clang.resultType(m));
        List<ParamDecl> params = new ArrayList<>();
        int n = clang.numArguments(m);
        for (int i = 0; i < n; i++) {
            MemorySegment a = clang.argument(m, i);
            String pname = clang.spelling(a);
            if (pname.isEmpty()) pname = "arg" + i;
            boolean hasDefault = false;
            for (MemorySegment ch : clang.children(a)) {
                int k = clang.kind(ch);
                if (k >= CXCursor_FirstExpr && k <= CXCursor_LastExpr) {
                    hasDefault = true;
                    break;
                }
            }
            params.add(new ParamDecl(pname, resolve(clang.cursorType(a)), hasDefault));
        }
        if (clang.isVariadic(m)) {
            params.add(new ParamDecl("varargs", TypeRef.unsupported("...", "variadic function"), false));
        }
        boolean method = kind == MethodDecl.Kind.METHOD;
        return new MethodDecl(kind, name, ret, params,
                freeFunction || (method && clang.isStatic(m)), !freeFunction && method && clang.isConstMethod(m),
                !freeFunction && method && clang.isVirtual(m), !freeFunction && method && clang.isPureVirtual(m),
                clang.availability(m) == CXAvailability_Deprecated, copyCtor,
                CommentCleaner.clean(clang.rawComment(m)), clang.usr(m));
    }

    // ---- types ---------------------------------------------------------------------------------

    /** Resolves a parameter or return type. */
    TypeRef resolve(MemorySegment type) {
        String spelling = clang.typeSpelling(type);
        MemorySegment can = clang.canonical(type);
        int ck = clang.typeKind(can);
        if (ck == CXType_RValueReference) {
            return TypeRef.unsupported(spelling, "rvalue reference");
        }
        if (ck == CXType_LValueReference) {
            MemorySegment pointee = clang.pointee(type);
            boolean isConst = clang.isConst(pointee) || clang.isConst(clang.canonical(pointee));
            TypeRef base = resolveBase(pointee, spelling);
            if (base.getKind() == TypeRef.Kind.UNSUPPORTED || base.getKind() == TypeRef.Kind.VOID) return base;
            if (base.getKind() == TypeRef.Kind.CSTRING) {
                return isConst ? base : TypeRef.unsupported(spelling, "reference to C string");
            }
            return new TypeRef(base.getKind(), isConst ? TypeRef.Indirection.CONST_REF : TypeRef.Indirection.REF,
                    base.getName(), spelling, null);
        }
        if (ck == CXType_Pointer) {
            MemorySegment pointee = clang.pointee(can);
            int pk = clang.typeKind(clang.canonical(pointee));
            if ((pk == CXType_Char_S || pk == CXType_SChar) && clang.isConst(pointee)) {
                return new TypeRef(TypeRef.Kind.CSTRING, TypeRef.Indirection.VALUE, "const char*", spelling, null);
            }
            TypeRef base = resolveBase(pointee, spelling);
            if (base.getKind() == TypeRef.Kind.CLASS) {
                return new TypeRef(TypeRef.Kind.CLASS,
                        clang.isConst(pointee) ? TypeRef.Indirection.CONST_PTR : TypeRef.Indirection.PTR,
                        base.getName(), spelling, null);
            }
            return TypeRef.unsupported(spelling, "pointer to " + clang.typeSpelling(pointee));
        }
        TypeRef base = resolveBase(type, spelling);
        return base;
    }

    private TypeRef resolveBase(MemorySegment type, String spelling) {
        MemorySegment can = clang.canonical(type);
        int ck = clang.typeKind(can);
        String prim = primitiveName(ck);
        if (ck == CXType_Void) return new TypeRef(TypeRef.Kind.VOID, TypeRef.Indirection.VALUE, null, spelling, null);
        if (prim != null) return new TypeRef(TypeRef.Kind.PRIMITIVE, TypeRef.Indirection.VALUE, prim, spelling, null);
        if (ck == CXType_Pointer) {
            MemorySegment pointee = clang.pointee(can);
            int pk = clang.typeKind(clang.canonical(pointee));
            if ((pk == CXType_Char_S || pk == CXType_SChar) && clang.isConst(pointee)) {
                return new TypeRef(TypeRef.Kind.CSTRING, TypeRef.Indirection.VALUE, "const char*", spelling, null);
            }
            return TypeRef.unsupported(spelling, "pointer type");
        }
        if (ck == CXType_Enum) {
            MemorySegment decl = clang.typeDeclaration(can);
            if (clang.kind(clang.semanticParent(decl)) != CXCursor_TranslationUnit || clang.isAnonymous(decl)) {
                return TypeRef.unsupported(spelling, "nested or anonymous enum");
            }
            return new TypeRef(TypeRef.Kind.ENUM, TypeRef.Indirection.VALUE, clang.spelling(decl), spelling, null);
        }
        if (ck == CXType_Record) {
            MemorySegment decl = clang.typeDeclaration(can);
            String declName = clang.spelling(decl);
            MemorySegment parent = clang.semanticParent(decl);
            if (declName.equals("handle") && clang.kind(parent) == CXCursor_Namespace
                    && clang.spelling(parent).equals("opencascade")) {
                MemorySegment arg = clang.canonical(clang.templateArgumentType(can, 0));
                if (clang.typeKind(arg) != CXType_Record) return TypeRef.unsupported(spelling, "handle of non class");
                MemorySegment argDecl = clang.typeDeclaration(arg);
                if (clang.kind(clang.semanticParent(argDecl)) != CXCursor_TranslationUnit
                        || clang.numTemplateArguments(arg) > 0) {
                    return TypeRef.unsupported(spelling, "handle of template or nested class");
                }
                return new TypeRef(TypeRef.Kind.HANDLE, TypeRef.Indirection.VALUE, clang.spelling(argDecl), spelling, null);
            }
            if (clang.numTemplateArguments(can) > 0) return TypeRef.unsupported(spelling, "template class");
            if (clang.kind(parent) != CXCursor_TranslationUnit) {
                return TypeRef.unsupported(spelling, "nested or namespaced class");
            }
            if (declName.isEmpty() || clang.isAnonymous(decl)) return TypeRef.unsupported(spelling, "anonymous class");
            if (declName.equals("TCollection_AsciiString")) {
                return new TypeRef(TypeRef.Kind.ASCII_STRING, TypeRef.Indirection.VALUE, declName, spelling, null);
            }
            if (declName.equals("TCollection_ExtendedString")) {
                return new TypeRef(TypeRef.Kind.EXTENDED_STRING, TypeRef.Indirection.VALUE, declName, spelling, null);
            }
            return new TypeRef(TypeRef.Kind.CLASS, TypeRef.Indirection.VALUE, declName, spelling, null);
        }
        return TypeRef.unsupported(spelling, "unsupported type kind " + ck);
    }

    /** Canonical C++ spelling for primitive type kinds, or null. */
    static String primitiveName(int kind) {
        return switch (kind) {
            case CXType_Bool -> "bool";
            case CXType_Char_S -> "char";
            case CXType_SChar -> "signed char";
            case CXType_Char_U, CXType_UChar -> "unsigned char";
            case CXType_Char16 -> "char16_t";
            case CXType_Short -> "short";
            case CXType_UShort -> "unsigned short";
            case CXType_Int -> "int";
            case CXType_UInt -> "unsigned int";
            case CXType_Long -> "long";
            case CXType_ULong -> "unsigned long";
            case CXType_LongLong -> "long long";
            case CXType_ULongLong -> "unsigned long long";
            case CXType_Float -> "float";
            case CXType_Double -> "double";
            default -> null;
        };
    }
}
