package de.cadoculus.occjfx.runtime;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.ref.Cleaner;

/**
 * Base class of all generated wrappers: a pointer to a native C++ object.
 * <p>
 * Owned objects are released when {@link #close()} is called or, at the latest, when the Java
 * object becomes unreachable ({@link Cleaner}). Borrowed objects (references into another
 * object, e.g. the result of {@code BRepPrimAPI_MakeBox.shape()} before copying) are never
 * released by Java; they keep their owner reachable so that the garbage collector does not
 * free it while they are in use.
 */
public abstract class OccObject implements AutoCloseable {

    private static final Cleaner CLEANER = Cleaner.create(r -> {
        Thread t = new Thread(r, "occjfx-cleaner");
        t.setDaemon(true);
        return t;
    });

    private final MemorySegment address;
    private final Object owner;
    private final Cleaner.Cleanable cleanable;
    private volatile boolean closed;

    protected OccObject(MemorySegment address, MethodHandle deleter, Object owner) {
        if (Native.isNull(address)) {
            throw new NullPointerException("native object pointer is NULL");
        }
        this.address = address;
        this.owner = owner;
        this.cleanable = deleter == null ? null : CLEANER.register(this, new Releaser(address, deleter));
    }

    /** The native pointer. */
    public final MemorySegment address() {
        if (closed) {
            throw new IllegalStateException(getClass().getSimpleName() + " has been closed");
        }
        return address;
    }

    /** True if Java releases the native object. */
    public final boolean isOwned() {
        return cleanable != null;
    }

    /** True after {@link #close()}. */
    public final boolean isClosed() {
        return closed;
    }

    /** The object this one was borrowed from, or {@code null}. */
    public final Object ownerRef() {
        return owner;
    }

    /**
     * Releases the native object now (for owned objects); afterwards this wrapper must not be
     * used. Borrowed objects obtained from this one become invalid as well.
     */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            if (cleanable != null) {
                cleanable.clean();
            }
        }
    }

    /** True if both wrappers point to the same native object. */
    public static boolean sameObject(OccObject a, OccObject b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.address.address() == b.address.address();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "@0x" + Long.toHexString(address.address())
                + (closed ? " (closed)" : cleanable == null ? " (borrowed)" : "");
    }

    /** Cleaning action; must not reference the wrapper itself. */
    private record Releaser(MemorySegment address, MethodHandle deleter) implements Runnable {
        @Override
        public void run() {
            try {
                deleter.invokeExact(address);
            } catch (Throwable t) {
                System.err.println("occjfx: failed to release native object: " + t);
            }
        }
    }
}
