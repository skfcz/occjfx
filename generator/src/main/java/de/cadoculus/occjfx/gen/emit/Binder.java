package de.cadoculus.occjfx.gen.emit;

import de.cadoculus.occjfx.gen.model.*;

import java.util.*;
import java.util.function.Predicate;

/**
 * Decides what of the parsed {@link ApiModel} is bound and how: selects classes and enums,
 * maps every parameter/return type to a {@link BoundType}, assigns unique C function names,
 * resolves Java overload / inheritance conflicts and records everything that is skipped.
 */
public final class Binder {

    /** Selection callbacks (implemented by the generator configuration). */
    public interface Selection {
        boolean classSelected(String name);

        boolean classExcluded(String name);

        boolean enumSelected(String name);

        boolean methodExcluded(String className, String method);

        boolean autoBases();
    }

    private static final Set<String> JAVA_KEYWORDS = Set.of("abstract", "assert", "boolean", "break", "byte", "case",
            "catch", "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends",
            "final", "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
            "interface", "long", "native", "new", "package", "private", "protected", "public", "return", "short",
            "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try",
            "void", "volatile", "while", "true", "false", "null", "var", "record", "yield", "sealed", "permits",
            "when", "_");
    private static final Set<String> C_KEYWORDS = Set.of("auto", "register", "signed", "unsigned", "struct",
            "union", "typedef", "extern", "sizeof", "inline", "restrict", "delete", "operator", "template",
            "typename", "namespace", "using", "friend", "virtual", "mutable", "explicit", "and", "or", "not",
            "xor", "bitand", "bitor", "compl", "export", "default", "new", "this", "const", "volatile", "int",
            "char", "short", "long", "float", "double", "void", "bool", "true", "false", "case", "switch",
            "class", "public", "private", "protected", "static", "goto", "return", "do", "while", "for", "if",
            "else", "break", "continue", "enum", "wchar_t", "nullptr", "decltype", "alignas", "alignof", "asm");
    /** Methods of OccObject / java.lang.Object that generated methods must not override. */
    private static final Set<String> RESERVED_METHODS = Set.of("address", "close", "isClosed", "getClass",
            "hashCode", "equals", "toString", "clone", "finalize", "notify", "notifyAll", "wait",
            "fromOwned", "fromBorrowed", "downcast", "ownerRef");

    private final ApiModel model;
    private final Selection sel;
    private final Binding binding;
    private final Map<String, BoundClass> classes = new LinkedHashMap<>();
    private final Map<String, BoundEnum> enums = new LinkedHashMap<>();
    private final Map<String, BoundPackage> packages = new TreeMap<>();
    private final Map<String, Boolean> copyableMemo = new HashMap<>();
    private final Map<String, Boolean> defaultCtorMemo = new HashMap<>();

    public Binder(ApiModel model, Selection sel, String javaPackage, String libraryName, String cPrefix) {
        this.model = model;
        this.sel = sel;
        this.binding = new Binding(javaPackage, libraryName, cPrefix);
    }

    public Binding bind() {
        // 1. class selection (+ base classes)
        Deque<String> todo = new ArrayDeque<>();
        for (ClassDecl c : model.getClasses().values()) {
            if (sel.classSelected(c.getName())) todo.add(c.getName());
        }
        Set<String> selected = new LinkedHashSet<>();
        while (!todo.isEmpty()) {
            String n = todo.poll();
            ClassDecl c = model.classNamed(n);
            if (c == null || sel.classExcluded(n) || !selected.add(n)) continue;
            if (sel.autoBases()) todo.addAll(c.getBases());
        }
        for (String n : topologicalOrder(selected)) {
            ClassDecl c = model.classNamed(n);
            String pkgName = c.getPackageName();
            BoundPackage pkg = pkg(pkgName);
            BoundClass bc = new BoundClass(c, binding.getCPrefix() + "_" + n, pkg.getJavaPackage());
            bc.pkg = pkg;
            bc.transientClass = model.derivesFrom(n, "Standard_Transient");
            bc.deletable = bc.transientClass || c.isDestructorPublic();
            bc.copyable = !bc.transientClass && !c.isNamespace() && isCopyable(n);
            classes.put(n, bc);
            pkg.getClasses().add(bc);
            pkg.getCppIncludes().add(c.getHeader());
        }
        for (BoundClass bc : classes.values()) {
            List<String> bases = bc.getDecl().getBases();
            if (!bases.isEmpty() && classes.containsKey(bases.getFirst())) {
                bc.javaBase = classes.get(bases.getFirst());
                addImport(bc, bc.javaBase.getJavaPackage(), bc.javaBase.getName());
            }
            bc.downcastable = bc.transientClass && classes.containsKey("Standard_Transient");
        }
        // 2. explicitly selected enums
        for (EnumDecl e : model.getEnums().values()) {
            if (sel.enumSelected(e.getName()) && !sel.classExcluded(e.getName())) enumFor(e.getName());
        }
        // 3. members, base classes first (needed for the Java override checks)
        for (BoundClass bc : classes.values()) bindMembers(bc);

        binding.classes.addAll(classes.values());
        binding.enums.addAll(enums.values());
        binding.packages.addAll(packages.values());
        return binding;
    }

    // ---- selection helpers ---------------------------------------------------------------------

    private BoundPackage pkg(String name) {
        return packages.computeIfAbsent(name,
                n -> new BoundPackage(n, binding.getJavaPackage() + "." + n.toLowerCase(Locale.ROOT)));
    }

    private List<String> topologicalOrder(Set<String> names) {
        List<String> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (String n : names) visitTopo(n, names, done, out);
        return out;
    }

    private void visitTopo(String n, Set<String> names, Set<String> done, List<String> out) {
        if (!names.contains(n) || !done.add(n)) return;
        for (String b : model.classNamed(n).getBases()) visitTopo(b, names, done, out);
        out.add(n);
    }

    private BoundEnum enumFor(String name) {
        BoundEnum be = enums.get(name);
        if (be != null) return be;
        EnumDecl e = model.getEnums().get(name);
        if (e == null || sel.classExcluded(name)) return null;
        BoundPackage pkg = pkg(e.getPackageName());
        be = new BoundEnum(e, pkg.getJavaPackage(), binding.getCPrefix() + "_" + name);
        be.pkg = pkg;
        Set<String> used = new HashSet<>();
        for (EnumDecl.Constant k : e.getConstants()) {
            String jn = k.getName();
            if (JAVA_KEYWORDS.contains(jn) || !used.add(jn)) jn = jn + "_";
            be.getConstants().add(new BoundEnum.Constant(jn, k.getValue(), k.getDoc()));
        }
        enums.put(name, be);
        pkg.getEnums().add(be);
        return be;
    }

    private boolean isCopyable(String name) {
        Boolean memo = copyableMemo.get(name);
        if (memo != null) return memo;
        copyableMemo.put(name, true); // recursion guard
        ClassDecl c = model.classNamed(name);
        boolean ok = true;
        if (c != null) {
            ok = !c.isAbstract() && !c.isDeletedCopyConstructor() && !(c.isDeclaresMove() && !c.isDeclaresCopy())
                    && !model.derivesFrom(name, "Standard_Transient");
            for (String b : c.getBases()) ok &= model.classNamed(b) == null || isCopyable(b);
            for (String f : c.getFieldTypes()) ok &= model.classNamed(f) == null || isCopyable(f);
        }
        copyableMemo.put(name, ok);
        return ok;
    }

    /** Has the class an implicit, usable default constructor? */
    private boolean hasImplicitDefaultCtor(String name) {
        Boolean memo = defaultCtorMemo.get(name);
        if (memo != null) return memo;
        defaultCtorMemo.put(name, false);
        ClassDecl c = model.classNamed(name);
        boolean ok = c != null && !c.isAbstract() && !c.isHasReferenceField();
        if (ok) {
            if (c.isAnyConstructorDeclared()) {
                ok = c.getConstructors().stream().anyMatch(m -> m.requiredParamCount() == 0);
            }
            for (String b : c.getBases()) ok &= hasImplicitDefaultCtor(b);
        }
        defaultCtorMemo.put(name, ok);
        return ok;
    }

    private void addImport(BoundClass bc, String javaPackage, String simpleName) {
        if (!javaPackage.equals(bc.getJavaPackage())) bc.javaImports.add(javaPackage + "." + simpleName);
    }

    private void skip(BoundClass bc, String member, String reason) {
        binding.skipped.add(new Binding.Skip(bc.getName(), member, reason));
    }

    // ---- members -------------------------------------------------------------------------------

    private void bindMembers(BoundClass bc) {
        ClassDecl c = bc.getDecl();
        Map<String, Integer> overloadCounter = new HashMap<>();
        Map<String, BoundFunction> ownSigs = new HashMap<>();

        List<MethodDecl> ctors = new ArrayList<>(c.getConstructors());
        if (!c.isNamespace() && !c.isAnyConstructorDeclared() && hasImplicitDefaultCtor(c.getName())) {
            ctors.add(new MethodDecl(MethodDecl.Kind.CONSTRUCTOR, c.getName(),
                    new TypeRef(TypeRef.Kind.VOID, TypeRef.Indirection.VALUE, null, "void", null), List.of(),
                    false, false, false, false, false, false, "Default constructor.", ""));
        }
        for (MethodDecl md : ctors) {
            if (c.isAbstract()) {
                skip(bc, md.signature(), "abstract class");
                continue;
            }
            if (!bc.isDeletable()) {
                skip(bc, md.signature(), "no public destructor");
                continue;
            }
            for (int arity = md.requiredParamCount(); arity <= md.getParams().size(); arity++) {
                bindFunction(bc, md, arity, overloadCounter, ownSigs);
            }
        }
        for (MethodDecl md : c.getMethods()) {
            if (sel.methodExcluded(c.getName(), md.getName())) {
                skip(bc, md.signature(), "excluded by configuration");
                continue;
            }
            for (int arity = md.requiredParamCount(); arity <= md.getParams().size(); arity++) {
                bindFunction(bc, md, arity, overloadCounter, ownSigs);
            }
        }
    }

    private void bindFunction(BoundClass bc, MethodDecl md, int arity, Map<String, Integer> overloadCounter,
                              Map<String, BoundFunction> ownSigs) {
        boolean ctor = md.getKind() == MethodDecl.Kind.CONSTRUCTOR;
        String sig = md.signature() + (arity < md.getParams().size() ? " [" + arity + " args]" : "");

        // parameters
        List<BoundParam> params = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < arity; i++) {
            ParamDecl p = md.getParams().get(i);
            String err = null;
            BoundType t = null;
            try {
                t = paramType(bc, p.getType());
            } catch (Unsupported u) {
                err = u.getMessage();
            }
            if (err != null) {
                skip(bc, sig, "parameter '" + p.getName() + "': " + err);
                return;
            }
            String n = identifier(p.getName());
            while (!names.add(n)) n = n + i;
            params.add(new BoundParam(n, t));
        }
        // return type
        BoundType ret;
        try {
            ret = ctor ? voidType() : returnType(bc, md.getReturnType());
        } catch (Unsupported u) {
            skip(bc, sig, "return type: " + u.getMessage());
            return;
        }

        BoundFunction.Kind kind = ctor ? BoundFunction.Kind.CONSTRUCTOR
                : md.isStatic() ? BoundFunction.Kind.STATIC : BoundFunction.Kind.METHOD;
        String base = ctor ? "new" : md.getName();
        int idx = overloadCounter.merge(base, 1, Integer::sum) - 1;
        String suffix = idx == 0 ? "" : "_" + idx;
        String cName = bc.getCName() + "__" + base + suffix;
        String handleName = (ctor ? "ctor" : "m_" + md.getName()) + suffix;
        String javaName = ctor ? bc.getName() : javaMethodName(md.getName());
        BoundFunction f = new BoundFunction(kind, bc, md.getName(), cName, handleName, javaName, params, ret,
                md.isConst(), md.isDeprecated() || bc.isDeprecated(), md.getDoc(), md.signature());

        // Java overload conflicts within the class
        String key = f.javaSignatureKey();
        BoundFunction prev = ownSigs.get(key);
        if (prev != null) {
            skip(bc, sig, "same Java signature as " + prev.getCppSignature());
            return;
        }
        // conflicts with inherited Java methods
        if (!ctor) {
            for (BoundClass a = bc.javaBase; a != null; a = a.javaBase) {
                BoundFunction inh = findBySignature(a, key);
                if (inh == null) continue;
                String problem = overrideProblem(f, inh);
                if (problem != null) {
                    skip(bc, sig, problem + " " + a.getName() + "::" + inh.getCppSignature());
                    return;
                }
                break;
            }
        }
        ownSigs.put(key, f);
        (ctor ? bc.constructors : bc.methods).add(f);

        for (BoundParam p : params) registerTypeUse(bc, p.getType());
        registerTypeUse(bc, ret);
    }

    private static BoundFunction findBySignature(BoundClass c, String key) {
        for (BoundFunction m : c.methods) if (m.javaSignatureKey().equals(key)) return m;
        return null;
    }

    /** Can {@code f} legally override/hide the inherited {@code inh} in Java? */
    private static String overrideProblem(BoundFunction f, BoundFunction inh) {
        if (f.isStatic() != inh.isStatic()) return "static/instance clash with inherited";
        BoundType r1 = f.getReturnType(), r2 = inh.getReturnType();
        if (r1.getJavaType().equals(r2.getJavaType())) return null;
        if (r1.getTarget() != null && r2.getTarget() != null && r1.getTarget().isJavaSubclassOf(r2.getTarget())) {
            return null; // covariant return
        }
        return "incompatible return type with inherited";
    }

    private void registerTypeUse(BoundClass bc, BoundType t) {
        if (t.getTarget() != null) {
            addImport(bc, t.getTarget().getJavaPackage(), t.getTarget().getName());
            bc.pkg.getCppIncludes().add(t.getTarget().getHeader());
        }
        if (t.getEnumTarget() != null) {
            addImport(bc, t.getEnumTarget().getJavaPackage(), t.getEnumTarget().getName());
            bc.pkg.getCppIncludes().add(t.getEnumTarget().getHeader());
        }
    }

    // ---- type mapping --------------------------------------------------------------------------

    private static final class Unsupported extends Exception {
        Unsupported(String msg) {
            super(msg, null, false, false);
        }
    }

    private record Prim(String cType, String java, String layout) {
    }

    private static final Map<String, Prim> PRIMS = Map.ofEntries(
            Map.entry("bool", new Prim("bool", "boolean", "JAVA_BOOLEAN")),
            Map.entry("char", new Prim("char", "byte", "JAVA_BYTE")),
            Map.entry("signed char", new Prim("int8_t", "byte", "JAVA_BYTE")),
            Map.entry("unsigned char", new Prim("uint8_t", "byte", "JAVA_BYTE")),
            Map.entry("char16_t", new Prim("uint16_t", "char", "JAVA_CHAR")),
            Map.entry("short", new Prim("int16_t", "short", "JAVA_SHORT")),
            Map.entry("unsigned short", new Prim("uint16_t", "short", "JAVA_SHORT")),
            Map.entry("int", new Prim("int32_t", "int", "JAVA_INT")),
            Map.entry("unsigned int", new Prim("uint32_t", "int", "JAVA_INT")),
            Map.entry("long", new Prim("int64_t", "long", "JAVA_LONG")),
            Map.entry("unsigned long", new Prim("uint64_t", "long", "JAVA_LONG")),
            Map.entry("long long", new Prim("int64_t", "long", "JAVA_LONG")),
            Map.entry("unsigned long long", new Prim("uint64_t", "long", "JAVA_LONG")),
            Map.entry("float", new Prim("float", "float", "JAVA_FLOAT")),
            Map.entry("double", new Prim("double", "double", "JAVA_DOUBLE")));

    private static BoundType voidType() {
        return new BoundType(BoundType.Category.VOID, null, "void", "void", "void", "void", null, null, null);
    }

    private BoundClass boundClass(String name) throws Unsupported {
        BoundClass t = classes.get(name);
        if (t == null) throw new Unsupported("class " + name + " is not bound");
        return t;
    }

    private BoundType paramType(BoundClass owner, TypeRef r) throws Unsupported {
        TypeRef.Indirection ind = r.getIndirection();
        switch (r.getKind()) {
            case PRIMITIVE -> {
                Prim p = PRIMS.get(r.getName());
                if (p == null) throw new Unsupported("primitive " + r.getName());
                if (ind == TypeRef.Indirection.REF) {
                    return new BoundType(BoundType.Category.PRIM_OUT, r, r.getName(), p.cType() + "*",
                            p.java() + "[]", "MemorySegment", "ADDRESS", null, null);
                }
                return new BoundType(BoundType.Category.PRIM, r, r.getName(), p.cType(), p.java(), p.java(),
                        p.layout(), null, null);
            }
            case ENUM -> {
                if (ind == TypeRef.Indirection.REF) throw new Unsupported("enum output parameter");
                BoundEnum e = enumFor(r.getName());
                if (e == null) throw new Unsupported("enum " + r.getName() + " not available");
                return new BoundType(BoundType.Category.ENUM, r, r.getName(), "int32_t", e.getName(), "int",
                        "JAVA_INT", null, e);
            }
            case CLASS -> {
                BoundClass t = boundClass(r.getName());
                if (ind == TypeRef.Indirection.VALUE && !t.isCopyable() && !t.isTransient()) {
                    throw new Unsupported("by-value parameter of non copyable " + t.getName());
                }
                boolean isConst = ind == TypeRef.Indirection.VALUE || ind == TypeRef.Indirection.CONST_REF
                        || ind == TypeRef.Indirection.CONST_PTR;
                return new BoundType(BoundType.Category.CLASS, r, t.getName(),
                        (isConst ? "const " : "") + t.getCName() + "*", t.getName(), "MemorySegment", "ADDRESS",
                        t, null);
            }
            case HANDLE -> {
                if (ind == TypeRef.Indirection.REF || ind == TypeRef.Indirection.PTR) {
                    throw new Unsupported("handle output parameter");
                }
                BoundClass t = boundClass(r.getName());
                if (!t.isTransient()) throw new Unsupported("handle of non transient " + t.getName());
                return new BoundType(BoundType.Category.HANDLE, r, t.getName(), t.getCName() + "*", t.getName(),
                        "MemorySegment", "ADDRESS", t, null);
            }
            case CSTRING -> {
                return new BoundType(BoundType.Category.CSTRING, r, "const char*", "const char*", "String",
                        "MemorySegment", "ADDRESS", null, null);
            }
            case ASCII_STRING -> {
                if (ind == TypeRef.Indirection.REF || ind == TypeRef.Indirection.PTR) {
                    throw new Unsupported("string output parameter");
                }
                return new BoundType(BoundType.Category.ASCII_STRING, r, "TCollection_AsciiString", "const char*",
                        "String", "MemorySegment", "ADDRESS", null, null);
            }
            case EXTENDED_STRING -> {
                if (ind == TypeRef.Indirection.REF || ind == TypeRef.Indirection.PTR) {
                    throw new Unsupported("string output parameter");
                }
                return new BoundType(BoundType.Category.EXTENDED_STRING, r, "TCollection_ExtendedString",
                        "const char*", "String", "MemorySegment", "ADDRESS", null, null);
            }
            case VOID -> throw new Unsupported("void parameter");
            default -> throw new Unsupported(r.getReason() + " (" + r.getSpelling() + ")");
        }
    }

    private BoundType returnType(BoundClass owner, TypeRef r) throws Unsupported {
        TypeRef.Indirection ind = r.getIndirection();
        switch (r.getKind()) {
            case VOID -> {
                return voidType();
            }
            case PRIMITIVE -> {
                Prim p = PRIMS.get(r.getName());
                if (p == null) throw new Unsupported("primitive " + r.getName());
                return new BoundType(BoundType.Category.PRIM, r, r.getName(), p.cType(), p.java(), p.java(),
                        p.layout(), null, null);
            }
            case ENUM -> {
                BoundEnum e = enumFor(r.getName());
                if (e == null) throw new Unsupported("enum " + r.getName() + " not available");
                return new BoundType(BoundType.Category.ENUM, r, r.getName(), "int32_t", e.getName(), "int",
                        "JAVA_INT", null, e);
            }
            case CLASS -> {
                BoundClass t = boundClass(r.getName());
                BoundType.Ownership own = switch (ind) {
                    case VALUE -> BoundType.Ownership.OWNED;
                    case CONST_REF -> t.isCopyable() && t.isDeletable() ? BoundType.Ownership.OWNED
                            : BoundType.Ownership.BORROWED;
                    default -> BoundType.Ownership.BORROWED;
                };
                if (own == BoundType.Ownership.OWNED && !t.isDeletable()) {
                    throw new Unsupported("returned " + t.getName() + " cannot be deleted");
                }
                if (ind == TypeRef.Indirection.VALUE && t.isTransient()) {
                    throw new Unsupported("transient object returned by value");
                }
                return new BoundType(BoundType.Category.CLASS, r, t.getName(), t.getCName() + "*", t.getName(),
                        "MemorySegment", "ADDRESS", t, null).withOwnership(own);
            }
            case HANDLE -> {
                BoundClass t = boundClass(r.getName());
                if (!t.isTransient()) throw new Unsupported("handle of non transient " + t.getName());
                return new BoundType(BoundType.Category.HANDLE, r, t.getName(), t.getCName() + "*", t.getName(),
                        "MemorySegment", "ADDRESS", t, null).withOwnership(BoundType.Ownership.OWNED);
            }
            case CSTRING -> {
                return new BoundType(BoundType.Category.CSTRING, r, "const char*", "const char*", "String",
                        "MemorySegment", "ADDRESS", null, null);
            }
            case ASCII_STRING -> {
                return new BoundType(BoundType.Category.ASCII_STRING, r, "TCollection_AsciiString", "char*", "String",
                        "MemorySegment", "ADDRESS", null, null);
            }
            case EXTENDED_STRING -> {
                return new BoundType(BoundType.Category.EXTENDED_STRING, r, "TCollection_ExtendedString", "char*",
                        "String", "MemorySegment", "ADDRESS", null, null);
            }
            default -> throw new Unsupported(r.getReason() + " (" + r.getSpelling() + ")");
        }
    }

    // ---- naming --------------------------------------------------------------------------------

    /** Identifier usable as parameter name in C, C++ and Java. */
    static String identifier(String name) {
        String n = name.replaceAll("[^A-Za-z0-9_]", "_");
        if (n.isEmpty() || Character.isDigit(n.charAt(0))) n = "p" + n;
        if (JAVA_KEYWORDS.contains(n) || C_KEYWORDS.contains(n)) n = n + "_";
        // avoid clashes with locals used by the templates
        if (n.startsWith("occjfx") || n.equals("self") || n.equals("result") || n.equals("arena")) n = n + "_";
        return n;
    }

    /** C++ method name to Java style: leading upper case run lowered ("IsDone" -> "isDone", "XYZ" -> "xyz"). */
    static String javaMethodName(String cpp) {
        int n = 0;
        while (n < cpp.length() && Character.isUpperCase(cpp.charAt(n))) n++;
        String j;
        if (n == 0) j = cpp;
        else if (n == 1 || n == cpp.length()) j = cpp.substring(0, n).toLowerCase(Locale.ROOT) + cpp.substring(n);
        else j = cpp.substring(0, n - 1).toLowerCase(Locale.ROOT) + cpp.substring(n - 1);
        j = j.replaceAll("[^A-Za-z0-9_]", "_");
        if (JAVA_KEYWORDS.contains(j) || RESERVED_METHODS.contains(j)) j = j + "_";
        return j;
    }

    /** Selection based on simple predicates (for tests). */
    public static Selection selection(Predicate<String> cls, Predicate<String> en) {
        return new Selection() {
            public boolean classSelected(String n) { return cls.test(n); }
            public boolean classExcluded(String n) { return false; }
            public boolean enumSelected(String n) { return en.test(n); }
            public boolean methodExcluded(String c, String m) { return false; }
            public boolean autoBases() { return true; }
        };
    }
}
