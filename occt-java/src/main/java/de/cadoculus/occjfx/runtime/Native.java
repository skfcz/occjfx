package de.cadoculus.occjfx.runtime;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.ADDRESS;

/**
 * Access to the native binding library ({@code libocctjfx}) and helpers used by the generated code.
 * <p>
 * The library is located with the system property {@code occjfx.library.path} (a directory) or
 * the environment variable {@code OCCJFX_LIBRARY_PATH}; otherwise the platform loader
 * ({@code LD_LIBRARY_PATH}, {@code PATH}, ...) is used. The library name defaults to
 * {@code occjfx} and can be changed with {@code occjfx.library.name}.
 */
public final class Native {

    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup LOOKUP = load();
    private static final MethodHandle LAST_ERROR = fn("occjfx_last_error",
            FunctionDescriptor.of(ADDRESS), Linker.Option.critical(false));
    private static final MethodHandle LAST_ERROR_TYPE = fn("occjfx_last_error_type", FunctionDescriptor.of(ADDRESS));
    private static final MethodHandle CLEAR_ERROR = fn("occjfx_clear_error", FunctionDescriptor.ofVoid());
    private static final MethodHandle FREE = fn("occjfx_free", FunctionDescriptor.ofVoid(ADDRESS));

    private Native() {
    }

    private static SymbolLookup load() {
        String name = System.getProperty("occjfx.library.name", "occjfx");
        String file = System.mapLibraryName(name);
        String dir = System.getProperty("occjfx.library.path");
        if (dir == null || dir.isBlank()) {
            dir = System.getenv("OCCJFX_LIBRARY_PATH");
        }
        if (dir != null && !dir.isBlank()) {
            Path p = Path.of(dir).resolve(file).toAbsolutePath();
            if (!Files.exists(p)) {
                throw new UnsatisfiedLinkError("occjfx native library not found: " + p);
            }
            return SymbolLookup.libraryLookup(p, Arena.global());
        }
        return SymbolLookup.libraryLookup(file, Arena.global());
    }

    /** Downcall handle for a function of the binding library. */
    public static MethodHandle fn(String name, FunctionDescriptor fd, Linker.Option... options) {
        MemorySegment sym = LOOKUP.find(name)
                .orElseThrow(() -> new UnsatisfiedLinkError("symbol " + name + " not found in occjfx library"));
        return LINKER.downcallHandle(sym, fd, options);
    }

    /** Symbol lookup of the binding library (for hand written extensions). */
    public static SymbolLookup lookup() {
        return LOOKUP;
    }

    /** Throws an {@link OcctException} if the last native call on this thread failed. */
    public static void check() {
        try {
            MemorySegment msg = (MemorySegment) LAST_ERROR.invokeExact();
            if (msg.address() == 0) {
                return;
            }
            String text = string(msg);
            String type = string((MemorySegment) LAST_ERROR_TYPE.invokeExact());
            CLEAR_ERROR.invokeExact();
            throw new OcctException(type, text);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /** Converts a throwable caught around {@code invokeExact} into an unchecked exception. */
    public static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException re) {
            return re;
        }
        if (t instanceof Error e) {
            throw e;
        }
        return new RuntimeException(t);
    }

    public static boolean isNull(MemorySegment p) {
        return p == null || p.address() == 0;
    }

    /** Pointer of a nullable object argument. */
    public static MemorySegment ptr(OccObject o) {
        return o == null ? MemorySegment.NULL : o.address();
    }

    /** Pointer of an object argument that must not be null (C++ reference). */
    public static MemorySegment ref(OccObject o, String name) {
        if (o == null) {
            throw new NullPointerException(name + " must not be null");
        }
        return o.address();
    }

    /** UTF-8 C string in the arena, NULL for null. */
    public static MemorySegment cstring(Arena arena, String s) {
        return s == null ? MemorySegment.NULL : arena.allocateFrom(s);
    }

    /** Java string of a borrowed C string, null for NULL. */
    public static String string(MemorySegment p) {
        return isNull(p) ? null : p.reinterpret(Long.MAX_VALUE).getString(0);
    }

    /** Java string of a C string allocated by the binding, which is released. */
    public static String stringAndFree(MemorySegment p) {
        if (isNull(p)) {
            return null;
        }
        try {
            return string(p);
        } finally {
            try {
                FREE.invokeExact(p);
            } catch (Throwable t) {
                throw rethrow(t);
            }
        }
    }
}
