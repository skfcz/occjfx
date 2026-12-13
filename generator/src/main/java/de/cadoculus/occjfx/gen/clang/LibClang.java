package de.cadoculus.occjfx.gen.clang;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static java.lang.foreign.ValueLayout.*;

/**
 * Minimal binding of the libclang C API (clang-c/Index.h) using the Java FFM API.
 * <p>
 * Only the stable C ABI of libclang is used, so no clang development headers are required:
 * the shared library {@code libclang.so} is enough. The struct layouts below mirror
 * {@code CXString}, {@code CXCursor}, {@code CXType} and {@code CXSourceLocation}.
 */
public final class LibClang {

    // ---- struct layouts --------------------------------------------------------------------
    public static final StructLayout CXString = MemoryLayout.structLayout(
            ADDRESS.withName("data"), JAVA_INT.withName("flags"), MemoryLayout.paddingLayout(4));
    public static final StructLayout CXCursor = MemoryLayout.structLayout(
            JAVA_INT.withName("kind"), JAVA_INT.withName("xdata"),
            MemoryLayout.sequenceLayout(3, ADDRESS).withName("data"));
    public static final StructLayout CXType = MemoryLayout.structLayout(
            JAVA_INT.withName("kind"), MemoryLayout.paddingLayout(4),
            MemoryLayout.sequenceLayout(2, ADDRESS).withName("data"));
    public static final StructLayout CXSourceLocation = MemoryLayout.structLayout(
            MemoryLayout.sequenceLayout(2, ADDRESS).withName("ptr_data"), JAVA_INT.withName("int_data"),
            MemoryLayout.paddingLayout(4));

    // ---- enum constants (subset of clang-c/Index.h) -----------------------------------------
    public static final int CXCursor_StructDecl = 2;
    public static final int CXCursor_UnionDecl = 3;
    public static final int CXCursor_ClassDecl = 4;
    public static final int CXCursor_EnumDecl = 5;
    public static final int CXCursor_FieldDecl = 6;
    public static final int CXCursor_EnumConstantDecl = 7;
    public static final int CXCursor_FunctionDecl = 8;
    public static final int CXCursor_ParmDecl = 10;
    public static final int CXCursor_TypedefDecl = 20;
    public static final int CXCursor_CXXMethod = 21;
    public static final int CXCursor_Namespace = 22;
    public static final int CXCursor_LinkageSpec = 23;
    public static final int CXCursor_Constructor = 24;
    public static final int CXCursor_Destructor = 25;
    public static final int CXCursor_ConversionFunction = 26;
    public static final int CXCursor_FunctionTemplate = 30;
    public static final int CXCursor_ClassTemplate = 31;
    public static final int CXCursor_TypeAliasDecl = 36;
    public static final int CXCursor_CXXAccessSpecifier = 39;
    public static final int CXCursor_TypeRef = 43;
    public static final int CXCursor_CXXBaseSpecifier = 44;
    public static final int CXCursor_TemplateRef = 45;
    public static final int CXCursor_NamespaceRef = 46;
    public static final int CXCursor_FirstExpr = 100;
    public static final int CXCursor_LastExpr = 199;
    public static final int CXCursor_TranslationUnit = 350;

    public static final int CX_CXXPublic = 1;
    public static final int CX_CXXProtected = 2;
    public static final int CX_CXXPrivate = 3;

    public static final int CXType_Invalid = 0;
    public static final int CXType_Unexposed = 1;
    public static final int CXType_Void = 2;
    public static final int CXType_Bool = 3;
    public static final int CXType_Char_U = 4;
    public static final int CXType_UChar = 5;
    public static final int CXType_Char16 = 6;
    public static final int CXType_Char32 = 7;
    public static final int CXType_UShort = 8;
    public static final int CXType_UInt = 9;
    public static final int CXType_ULong = 10;
    public static final int CXType_ULongLong = 11;
    public static final int CXType_Char_S = 13;
    public static final int CXType_SChar = 14;
    public static final int CXType_WChar = 15;
    public static final int CXType_Short = 16;
    public static final int CXType_Int = 17;
    public static final int CXType_Long = 18;
    public static final int CXType_LongLong = 19;
    public static final int CXType_Float = 21;
    public static final int CXType_Double = 22;
    public static final int CXType_LongDouble = 23;
    public static final int CXType_NullPtr = 24;
    public static final int CXType_Pointer = 101;
    public static final int CXType_LValueReference = 103;
    public static final int CXType_RValueReference = 104;
    public static final int CXType_Record = 105;
    public static final int CXType_Enum = 106;
    public static final int CXType_Typedef = 107;
    public static final int CXType_FunctionProto = 111;
    public static final int CXType_ConstantArray = 112;
    public static final int CXType_IncompleteArray = 114;
    public static final int CXType_MemberPointer = 117;
    public static final int CXType_Auto = 118;
    public static final int CXType_Elaborated = 119;

    public static final int CXChildVisit_Break = 0;
    public static final int CXChildVisit_Continue = 1;
    public static final int CXChildVisit_Recurse = 2;

    public static final int CXTranslationUnit_DetailedPreprocessingRecord = 0x01;
    public static final int CXTranslationUnit_SkipFunctionBodies = 0x40;
    public static final int CXTranslationUnit_KeepGoing = 0x200;

    public static final int CXAvailability_Available = 0;
    public static final int CXAvailability_Deprecated = 1;
    public static final int CXAvailability_NotAvailable = 2;

    public static final int CXDiagnostic_Error = 3;
    public static final int CXDiagnostic_Fatal = 4;

    // ---- function handles -------------------------------------------------------------------
    private final Arena libArena = Arena.ofShared();
    private final SymbolLookup lookup;
    private final Linker linker = Linker.nativeLinker();

    private final MethodHandle createIndex, disposeIndex, parseTranslationUnit, disposeTranslationUnit,
            getTranslationUnitCursor, visitChildren, getCursorKind, getCursorSpelling, getCString,
            disposeString, getCursorType, getTypeSpelling, getCanonicalType, getPointeeType,
            isConstQualifiedType, getTypeDeclaration, getCursorResultType, cursorGetNumArguments,
            cursorGetArgument, getCXXAccessSpecifier, methodIsStatic, methodIsConst, methodIsVirtual,
            methodIsPureVirtual, methodIsDeleted, recordIsAbstract, ctorIsCopy, ctorIsMove,
            isCursorDefinition, getEnumConstantDeclValue, getCursorLocation, getSpellingLocation,
            getFileName, typeGetNumTemplateArguments, typeGetTemplateArgumentAsType, typeGetNamedType,
            getTypedefDeclUnderlyingType, getCursorSemanticParent, cursorIsVariadic, getCursorAvailability,
            cursorGetRawCommentText, getNumDiagnostics, getDiagnostic, formatDiagnostic, getDiagnosticSeverity,
            disposeDiagnostic, getCursorUSR, equalCursors, getEnumDeclIntegerType, getArraySize, getArrayElementType,
            getTypedefName, isAnonymous, getCursorDefinition, typeGetSizeOf, isVirtualBase;

    private final MethodHandle visitorTarget;
    private final MethodHandle toggleCrashRecovery;

    /**
     * libclang's crash recovery installs signal handlers (SIGSEGV, SIGBUS, ...) that break the
     * JVM, which uses these signals internally. clang_createIndex enables it again unless the
     * environment variable LIBCLANG_DISABLE_CRASH_RECOVERY is set, so this is called after it too.
     */
    private void disableCrashRecovery() {
        try {
            toggleCrashRecovery.invokeExact(0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public LibClang(Path library) {
        if (!Files.exists(library)) {
            throw new IllegalArgumentException("libclang not found: " + library);
        }
        lookup = SymbolLookup.libraryLookup(library, libArena);
        createIndex = fn("clang_createIndex", FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT));
        disposeIndex = fn("clang_disposeIndex", FunctionDescriptor.ofVoid(ADDRESS));
        parseTranslationUnit = fn("clang_parseTranslationUnit",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
        disposeTranslationUnit = fn("clang_disposeTranslationUnit", FunctionDescriptor.ofVoid(ADDRESS));
        getTranslationUnitCursor = fn("clang_getTranslationUnitCursor", FunctionDescriptor.of(CXCursor, ADDRESS));
        visitChildren = fn("clang_visitChildren", FunctionDescriptor.of(JAVA_INT, CXCursor, ADDRESS, ADDRESS));
        getCursorKind = fn("clang_getCursorKind", FunctionDescriptor.of(JAVA_INT, CXCursor));
        getCursorSpelling = fn("clang_getCursorSpelling", FunctionDescriptor.of(CXString, CXCursor));
        getCString = fn("clang_getCString", FunctionDescriptor.of(ADDRESS, CXString));
        disposeString = fn("clang_disposeString", FunctionDescriptor.ofVoid(CXString));
        getCursorType = fn("clang_getCursorType", FunctionDescriptor.of(CXType, CXCursor));
        getTypeSpelling = fn("clang_getTypeSpelling", FunctionDescriptor.of(CXString, CXType));
        getCanonicalType = fn("clang_getCanonicalType", FunctionDescriptor.of(CXType, CXType));
        getPointeeType = fn("clang_getPointeeType", FunctionDescriptor.of(CXType, CXType));
        isConstQualifiedType = fn("clang_isConstQualifiedType", FunctionDescriptor.of(JAVA_INT, CXType));
        getTypeDeclaration = fn("clang_getTypeDeclaration", FunctionDescriptor.of(CXCursor, CXType));
        getCursorResultType = fn("clang_getCursorResultType", FunctionDescriptor.of(CXType, CXCursor));
        cursorGetNumArguments = fn("clang_Cursor_getNumArguments", FunctionDescriptor.of(JAVA_INT, CXCursor));
        cursorGetArgument = fn("clang_Cursor_getArgument", FunctionDescriptor.of(CXCursor, CXCursor, JAVA_INT));
        getCXXAccessSpecifier = fn("clang_getCXXAccessSpecifier", FunctionDescriptor.of(JAVA_INT, CXCursor));
        methodIsStatic = fn("clang_CXXMethod_isStatic", FunctionDescriptor.of(JAVA_INT, CXCursor));
        methodIsConst = fn("clang_CXXMethod_isConst", FunctionDescriptor.of(JAVA_INT, CXCursor));
        methodIsVirtual = fn("clang_CXXMethod_isVirtual", FunctionDescriptor.of(JAVA_INT, CXCursor));
        methodIsPureVirtual = fn("clang_CXXMethod_isPureVirtual", FunctionDescriptor.of(JAVA_INT, CXCursor));
        methodIsDeleted = fnOptional("clang_CXXMethod_isDeleted", FunctionDescriptor.of(JAVA_INT, CXCursor));
        recordIsAbstract = fn("clang_CXXRecord_isAbstract", FunctionDescriptor.of(JAVA_INT, CXCursor));
        ctorIsCopy = fn("clang_CXXConstructor_isCopyConstructor", FunctionDescriptor.of(JAVA_INT, CXCursor));
        ctorIsMove = fn("clang_CXXConstructor_isMoveConstructor", FunctionDescriptor.of(JAVA_INT, CXCursor));
        isCursorDefinition = fn("clang_isCursorDefinition", FunctionDescriptor.of(JAVA_INT, CXCursor));
        getEnumConstantDeclValue = fn("clang_getEnumConstantDeclValue", FunctionDescriptor.of(JAVA_LONG, CXCursor));
        getCursorLocation = fn("clang_getCursorLocation", FunctionDescriptor.of(CXSourceLocation, CXCursor));
        getSpellingLocation = fn("clang_getSpellingLocation",
                FunctionDescriptor.ofVoid(CXSourceLocation, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        getFileName = fn("clang_getFileName", FunctionDescriptor.of(CXString, ADDRESS));
        typeGetNumTemplateArguments = fn("clang_Type_getNumTemplateArguments", FunctionDescriptor.of(JAVA_INT, CXType));
        typeGetTemplateArgumentAsType = fn("clang_Type_getTemplateArgumentAsType",
                FunctionDescriptor.of(CXType, CXType, JAVA_INT));
        typeGetNamedType = fn("clang_Type_getNamedType", FunctionDescriptor.of(CXType, CXType));
        getTypedefDeclUnderlyingType = fn("clang_getTypedefDeclUnderlyingType", FunctionDescriptor.of(CXType, CXCursor));
        getCursorSemanticParent = fn("clang_getCursorSemanticParent", FunctionDescriptor.of(CXCursor, CXCursor));
        cursorIsVariadic = fn("clang_Cursor_isVariadic", FunctionDescriptor.of(JAVA_INT, CXCursor));
        getCursorAvailability = fn("clang_getCursorAvailability", FunctionDescriptor.of(JAVA_INT, CXCursor));
        cursorGetRawCommentText = fn("clang_Cursor_getRawCommentText", FunctionDescriptor.of(CXString, CXCursor));
        getNumDiagnostics = fn("clang_getNumDiagnostics", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getDiagnostic = fn("clang_getDiagnostic", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
        formatDiagnostic = fn("clang_formatDiagnostic", FunctionDescriptor.of(CXString, ADDRESS, JAVA_INT));
        getDiagnosticSeverity = fn("clang_getDiagnosticSeverity", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        disposeDiagnostic = fn("clang_disposeDiagnostic", FunctionDescriptor.ofVoid(ADDRESS));
        getCursorUSR = fn("clang_getCursorUSR", FunctionDescriptor.of(CXString, CXCursor));
        equalCursors = fn("clang_equalCursors", FunctionDescriptor.of(JAVA_INT, CXCursor, CXCursor));
        getEnumDeclIntegerType = fn("clang_getEnumDeclIntegerType", FunctionDescriptor.of(CXType, CXCursor));
        getArraySize = fn("clang_getArraySize", FunctionDescriptor.of(JAVA_LONG, CXType));
        getArrayElementType = fn("clang_getArrayElementType", FunctionDescriptor.of(CXType, CXType));
        getTypedefName = fn("clang_getTypedefName", FunctionDescriptor.of(CXString, CXType));
        isAnonymous = fn("clang_Cursor_isAnonymous", FunctionDescriptor.of(JAVA_INT, CXCursor));
        getCursorDefinition = fn("clang_getCursorDefinition", FunctionDescriptor.of(CXCursor, CXCursor));
        typeGetSizeOf = fn("clang_Type_getSizeOf", FunctionDescriptor.of(JAVA_LONG, CXType));
        // libclang's crash recovery installs signal handlers (SIGSEGV, ...) that break the JVM,
        // which uses these signals internally: switch it off before anything else happens.
        toggleCrashRecovery = fn("clang_toggleCrashRecovery", FunctionDescriptor.ofVoid(JAVA_INT));
        disableCrashRecovery();
        isVirtualBase = fn("clang_isVirtualBase", FunctionDescriptor.of(JAVA_INT, CXCursor));
        try {
            visitorTarget = MethodHandles.lookup().findStatic(LibClang.class, "dispatchVisit",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class, MemorySegment.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private MethodHandle fn(String name, FunctionDescriptor fd) {
        MemorySegment sym = lookup.find(name).orElseThrow(() -> new UnsatisfiedLinkError("libclang: missing " + name));
        return linker.downcallHandle(sym, fd);
    }

    private MethodHandle fnOptional(String name, FunctionDescriptor fd) {
        return lookup.find(name).map(s -> linker.downcallHandle(s, fd)).orElse(null);
    }

    // Struct results (cursors, types, strings) are small; they are allocated in an automatic
    // arena and reclaimed by the garbage collector once unreachable.
    private static final Arena AUTO = Arena.ofAuto();

    static Arena arena() {
        return AUTO;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException re) return re;
        if (t instanceof Error e) throw e;
        return new RuntimeException(t);
    }

    // ---- index & translation unit -----------------------------------------------------------

    public MemorySegment createIndex() {
        try {
            MemorySegment idx = (MemorySegment) createIndex.invokeExact(0, 0);
            disableCrashRecovery();
            return idx;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void disposeIndex(MemorySegment idx) {
        try {
            disposeIndex.invokeExact(idx);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment parse(MemorySegment index, String file, List<String> args, int options) {
        try (Arena tmp = Arena.ofConfined()) {
            MemorySegment argv = tmp.allocate(ADDRESS, args.size());
            for (int i = 0; i < args.size(); i++) {
                argv.setAtIndex(ADDRESS, i, tmp.allocateFrom(args.get(i)));
            }
            return (MemorySegment) parseTranslationUnit.invokeExact(index, tmp.allocateFrom(file), argv,
                    args.size(), MemorySegment.NULL, 0, options);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void disposeTranslationUnit(MemorySegment tu) {
        try {
            disposeTranslationUnit.invokeExact(tu);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public List<Diagnostic> diagnostics(MemorySegment tu) {
        List<Diagnostic> out = new ArrayList<>();
        try {
            int n = (int) getNumDiagnostics.invokeExact(tu);
            for (int i = 0; i < n; i++) {
                MemorySegment d = (MemorySegment) getDiagnostic.invokeExact(tu, i);
                int sev = (int) getDiagnosticSeverity.invokeExact(d);
                MemorySegment s = (MemorySegment) formatDiagnostic.invokeExact((SegmentAllocator) arena(), d, 0x1 | 0x2);
                out.add(new Diagnostic(sev, string(s)));
                disposeDiagnostic.invokeExact(d);
            }
        } catch (Throwable t) {
            throw rethrow(t);
        }
        return out;
    }

    public record Diagnostic(int severity, String message) {
        public boolean isError() {
            return severity >= CXDiagnostic_Error;
        }
    }

    public MemorySegment translationUnitCursor(MemorySegment tu) {
        try {
            return (MemorySegment) getTranslationUnitCursor.invokeExact((SegmentAllocator) arena(), tu);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---- visiting ---------------------------------------------------------------------------

    private static final ThreadLocal<ArrayList<BiFunction<MemorySegment, MemorySegment, Integer>>> VISITORS =
            ThreadLocal.withInitial(ArrayList::new);

    /** Upcall target: dispatches to the innermost active Java visitor (visits may nest). */
    private static int dispatchVisit(MemorySegment cursor, MemorySegment parent, MemorySegment data) {
        var stack = VISITORS.get();
        var v = stack.get(stack.size() - 1);
        // the cursor structs passed to the upcall are only valid during the call: copy them
        MemorySegment c = arena().allocate(CXCursor).copyFrom(cursor);
        MemorySegment p = arena().allocate(CXCursor).copyFrom(parent);
        try {
            return v.apply(c, p);
        } catch (RuntimeException e) {
            // never let an exception unwind through native frames
            e.printStackTrace();
            return CXChildVisit_Break;
        }
    }

    private MemorySegment visitorStub;

    /** Visits the children of a cursor. The visitor returns one of the CXChildVisit constants. */
    public void visitChildren(MemorySegment cursor, BiFunction<MemorySegment, MemorySegment, Integer> visitor) {
        if (visitorStub == null) {
            visitorStub = linker.upcallStub(visitorTarget,
                    FunctionDescriptor.of(JAVA_INT, CXCursor, CXCursor, ADDRESS), libArena);
        }
        var stack = VISITORS.get();
        stack.add(visitor);
        try {
            int ignored = (int) visitChildren.invokeExact(cursor, visitorStub, MemorySegment.NULL);
        } catch (Throwable t) {
            throw rethrow(t);
        } finally {
            stack.remove(stack.size() - 1);
        }
    }

    /** Convenience: collect direct children. */
    public List<MemorySegment> children(MemorySegment cursor) {
        List<MemorySegment> out = new ArrayList<>();
        visitChildren(cursor, (c, p) -> {
            out.add(c);
            return CXChildVisit_Continue;
        });
        return out;
    }

    // ---- strings ----------------------------------------------------------------------------

    /** Converts a CXString to a Java string and disposes it. */
    public String string(MemorySegment cxString) {
        try {
            MemorySegment p = (MemorySegment) getCString.invokeExact(cxString);
            String s = p.equals(MemorySegment.NULL) ? "" : p.reinterpret(Long.MAX_VALUE).getString(0);
            disposeString.invokeExact(cxString);
            return s;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---- cursors ----------------------------------------------------------------------------

    public int kind(MemorySegment cursor) {
        return cursor.get(JAVA_INT, 0);
    }

    public String spelling(MemorySegment cursor) {
        try {
            return string((MemorySegment) getCursorSpelling.invokeExact((SegmentAllocator) arena(), cursor));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public String usr(MemorySegment cursor) {
        try {
            return string((MemorySegment) getCursorUSR.invokeExact((SegmentAllocator) arena(), cursor));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public String rawComment(MemorySegment cursor) {
        try {
            return string((MemorySegment) cursorGetRawCommentText.invokeExact((SegmentAllocator) arena(), cursor));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment cursorType(MemorySegment cursor) {
        try {
            return (MemorySegment) getCursorType.invokeExact((SegmentAllocator) arena(), cursor);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment resultType(MemorySegment cursor) {
        try {
            return (MemorySegment) getCursorResultType.invokeExact((SegmentAllocator) arena(), cursor);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public int numArguments(MemorySegment cursor) {
        try {
            return (int) cursorGetNumArguments.invokeExact(cursor);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment argument(MemorySegment cursor, int i) {
        try {
            return (MemorySegment) cursorGetArgument.invokeExact((SegmentAllocator) arena(), cursor, i);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public int access(MemorySegment cursor) {
        return intCall(getCXXAccessSpecifier, cursor);
    }

    public boolean isStatic(MemorySegment c) {
        return intCall(methodIsStatic, c) != 0;
    }

    public boolean isConstMethod(MemorySegment c) {
        return intCall(methodIsConst, c) != 0;
    }

    public boolean isVirtual(MemorySegment c) {
        return intCall(methodIsVirtual, c) != 0;
    }

    public boolean isPureVirtual(MemorySegment c) {
        return intCall(methodIsPureVirtual, c) != 0;
    }

    public boolean isDeleted(MemorySegment c) {
        return methodIsDeleted != null && intCall(methodIsDeleted, c) != 0;
    }

    public boolean isAbstract(MemorySegment c) {
        return intCall(recordIsAbstract, c) != 0;
    }

    public boolean isCopyConstructor(MemorySegment c) {
        return intCall(ctorIsCopy, c) != 0;
    }

    public boolean isMoveConstructor(MemorySegment c) {
        return intCall(ctorIsMove, c) != 0;
    }

    public boolean isDefinition(MemorySegment c) {
        return intCall(isCursorDefinition, c) != 0;
    }

    public boolean isVariadic(MemorySegment c) {
        return intCall(cursorIsVariadic, c) != 0;
    }

    public boolean isVirtualBase(MemorySegment c) {
        return intCall(isVirtualBase, c) != 0;
    }

    public boolean isAnonymous(MemorySegment c) {
        return intCall(isAnonymous, c) != 0;
    }

    public int availability(MemorySegment c) {
        return intCall(getCursorAvailability, c);
    }

    public long enumConstantValue(MemorySegment c) {
        try {
            return (long) getEnumConstantDeclValue.invokeExact(c);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment semanticParent(MemorySegment c) {
        try {
            return (MemorySegment) getCursorSemanticParent.invokeExact((SegmentAllocator) arena(), c);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment definition(MemorySegment c) {
        try {
            return (MemorySegment) getCursorDefinition.invokeExact((SegmentAllocator) arena(), c);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean equal(MemorySegment a, MemorySegment b) {
        try {
            return (int) equalCursors.invokeExact(a, b) != 0;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment typedefUnderlying(MemorySegment c) {
        try {
            return (MemorySegment) getTypedefDeclUnderlyingType.invokeExact((SegmentAllocator) arena(), c);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment enumIntegerType(MemorySegment c) {
        try {
            return (MemorySegment) getEnumDeclIntegerType.invokeExact((SegmentAllocator) arena(), c);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** File (absolute path as clang sees it), line of the spelling location of a cursor. */
    public Location location(MemorySegment cursor) {
        try {
            MemorySegment loc = (MemorySegment) getCursorLocation.invokeExact((SegmentAllocator) arena(), cursor);
            try (Arena tmp = Arena.ofConfined()) {
                MemorySegment file = tmp.allocate(ADDRESS);
                MemorySegment line = tmp.allocate(JAVA_INT);
                getSpellingLocation.invokeExact(loc, file, line, MemorySegment.NULL, MemorySegment.NULL);
                MemorySegment f = file.get(ADDRESS, 0);
                String name = f.equals(MemorySegment.NULL) ? ""
                        : string((MemorySegment) getFileName.invokeExact((SegmentAllocator) arena(), f));
                return new Location(name, line.get(JAVA_INT, 0));
            }
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public record Location(String file, int line) {
    }

    // ---- types ------------------------------------------------------------------------------

    public int typeKind(MemorySegment type) {
        return type.get(JAVA_INT, 0);
    }

    public String typeSpelling(MemorySegment type) {
        try {
            return string((MemorySegment) getTypeSpelling.invokeExact((SegmentAllocator) arena(), type));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public String typedefName(MemorySegment type) {
        try {
            return string((MemorySegment) getTypedefName.invokeExact((SegmentAllocator) arena(), type));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment canonical(MemorySegment type) {
        return typeCall(getCanonicalType, type);
    }

    public MemorySegment pointee(MemorySegment type) {
        return typeCall(getPointeeType, type);
    }

    public MemorySegment namedType(MemorySegment type) {
        return typeCall(typeGetNamedType, type);
    }

    public MemorySegment arrayElementType(MemorySegment type) {
        return typeCall(getArrayElementType, type);
    }

    public long arraySize(MemorySegment type) {
        try {
            return (long) getArraySize.invokeExact(type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public long sizeOf(MemorySegment type) {
        try {
            return (long) typeGetSizeOf.invokeExact(type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean isConst(MemorySegment type) {
        try {
            return (int) isConstQualifiedType.invokeExact(type) != 0;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment typeDeclaration(MemorySegment type) {
        try {
            return (MemorySegment) getTypeDeclaration.invokeExact((SegmentAllocator) arena(), type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public int numTemplateArguments(MemorySegment type) {
        try {
            return (int) typeGetNumTemplateArguments.invokeExact(type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public MemorySegment templateArgumentType(MemorySegment type, int i) {
        try {
            return (MemorySegment) typeGetTemplateArgumentAsType.invokeExact((SegmentAllocator) arena(), type, i);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private MemorySegment typeCall(MethodHandle h, MemorySegment type) {
        try {
            return (MemorySegment) h.invokeExact((SegmentAllocator) arena(), type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private int intCall(MethodHandle h, MemorySegment cursor) {
        try {
            return (int) h.invokeExact(cursor);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }
}
