package de.cadoculus.occjfx.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Locates and loads the native libraries of the binding.
 * <p>
 * Search order:
 * <ol>
 *   <li>a directory given by the system property {@code occjfx.library.path} or the environment
 *       variable {@code OCCJFX_LIBRARY_PATH} (development: the CMake build directory);</li>
 *   <li>the libraries bundled in a {@code natives-<platform>} classifier jar of {@code occt-java}
 *       on the class or module path ({@value #RESOURCE_ROOT}{@code <platform>/}). They are
 *       extracted once into a cache directory and loaded in the order of the manifest
 *       {@value #MANIFEST} (dependencies first; Windows has no RPATH);</li>
 *   <li>the platform loader by name ({@code LD_LIBRARY_PATH}, {@code PATH}, ...).</li>
 * </ol>
 * System properties:
 * <ul>
 *   <li>{@code occjfx.library.name}: base name of the binding library, default {@code occjfx};</li>
 *   <li>{@code occjfx.natives.cache} (or {@code OCCJFX_NATIVES_CACHE}): cache directory, default
 *       {@code $XDG_CACHE_HOME/occjfx/natives} ({@code ~/.cache/...}) on Linux,
 *       {@code %LOCALAPPDATA%\occjfx\natives} on Windows;</li>
 *   <li>{@code occjfx.natives.platform}: platform id instead of the detected one, e.g.
 *       {@code linux-x86_64}, {@code windows-x86_64}.</li>
 * </ul>
 */
final class NativeLoader {

    /** Resource folder of the natives in the classifier jars, followed by the platform id. */
    static final String RESOURCE_ROOT = "META-INF/native/occjfx/";
    /** Manifest of a platform folder: {@code sha256 size file} per library, in load order. */
    static final String MANIFEST = "occjfx-natives.txt";

    record Entry(String sha256, long size, String file) {
    }

    /** Where the binding library was loaded from, for diagnostics. */
    static volatile String source = "not loaded";

    private NativeLoader() {
    }

    static SymbolLookup load(String libraryName, Arena arena) {
        String file = System.mapLibraryName(libraryName);

        String dir = System.getProperty("occjfx.library.path");
        if (dir == null || dir.isBlank()) {
            dir = System.getenv("OCCJFX_LIBRARY_PATH");
        }
        if (dir != null && !dir.isBlank()) {
            Path p = Path.of(dir).resolve(file).toAbsolutePath();
            if (!Files.exists(p)) {
                throw new UnsatisfiedLinkError("occjfx native library not found: " + p);
            }
            source = p.toString();
            return SymbolLookup.libraryLookup(p, arena);
        }

        String platform = platform();
        String base = RESOURCE_ROOT + platform + "/";
        URL manifest = resource(base + MANIFEST);
        if (manifest != null) {
            return loadBundled(base, manifest, platform, file, arena);
        }

        try {
            SymbolLookup lookup = SymbolLookup.libraryLookup(file, arena);
            source = file + " (system library path)";
            return lookup;
        } catch (IllegalArgumentException e) {
            UnsatisfiedLinkError error = new UnsatisfiedLinkError("occjfx native library " + file
                    + " not found. Add the dependency de.cadoculus.occjfx:occt-java with classifier natives-"
                    + platform + ", or set -Doccjfx.library.path=<directory>");
            error.initCause(e);
            throw error;
        }
    }

    /** Platform id as used for the classifier jars: {@code <os>-<arch>}. */
    static String platform() {
        String override = System.getProperty("occjfx.natives.platform");
        if (override != null && !override.isBlank()) {
            return override;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String osId;
        if (os.startsWith("windows")) {
            osId = "windows";
        } else if (os.startsWith("mac") || os.contains("darwin")) {
            osId = "osx";
        } else if (os.contains("linux")) {
            osId = "linux";
        } else {
            osId = os.replaceAll("[^a-z0-9]", "");
        }
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String archId = switch (arch) {
            case "amd64", "x86_64", "x64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            default -> arch.replaceAll("[^a-z0-9_]", "");
        };
        return osId + "-" + archId;
    }

    private static SymbolLookup loadBundled(String base, URL manifestUrl, String platform, String mainFile,
                                            Arena arena) {
        Path dir = null;
        try {
            byte[] manifestBytes;
            try (InputStream in = manifestUrl.openStream()) {
                manifestBytes = in.readAllBytes();
            }
            List<Entry> entries = parse(new String(manifestBytes, StandardCharsets.UTF_8));
            if (entries.stream().noneMatch(e -> e.file().equals(mainFile))) {
                throw new UnsatisfiedLinkError(manifestUrl + " does not list " + mainFile);
            }
            // a different build gives a different manifest (hashes): never mix versions
            String key = HexFormat.of().formatHex(sha256().digest(manifestBytes)).substring(0, 16);
            dir = cacheRoot().resolve(key).resolve(platform);
            extract(base, entries, dir);

            SymbolLookup main = null;
            for (Entry e : entries) {
                SymbolLookup lookup = SymbolLookup.libraryLookup(dir.resolve(e.file()), arena);
                if (e.file().equals(mainFile)) {
                    main = lookup;
                }
            }
            source = dir.resolve(mainFile) + " (from " + manifestUrl + ")";
            return main;
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            UnsatisfiedLinkError error = new UnsatisfiedLinkError("cannot load the occjfx natives for " + platform
                    + (dir == null ? "" : " from " + dir) + ": " + e.getMessage()
                    + (platform.startsWith("linux") ? " (system libraries needed: libGL, libX11)" : ""));
            error.initCause(e);
            throw error;
        }
    }

    static List<Entry> parse(String manifest) {
        List<Entry> entries = new ArrayList<>();
        for (String line : manifest.split("\\R")) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+", 3);
            if (parts.length != 3 || parts[2].contains("/") || parts[2].contains("\\") || parts[2].startsWith(".")) {
                throw new IllegalArgumentException("invalid line in " + MANIFEST + ": " + line);
            }
            entries.add(new Entry(parts[0], Long.parseLong(parts[1]), parts[2]));
        }
        return entries;
    }

    /**
     * Copies the libraries that are missing (or incomplete) in {@code dir}. A file lock keeps
     * concurrently starting JVMs apart; files appear under their final name only when complete
     * and verified.
     */
    private static void extract(String base, List<Entry> entries, Path dir) throws IOException {
        Files.createDirectories(dir);
        try (FileChannel channel = FileChannel.open(dir.resolve(".lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            for (Entry e : entries) {
                Path target = dir.resolve(e.file());
                if (Files.isRegularFile(target) && Files.size(target) == e.size()) {
                    continue;
                }
                URL url = resource(base + e.file());
                if (url == null) {
                    throw new IOException("resource " + base + e.file() + " is missing");
                }
                Path tmp = Files.createTempFile(dir, e.file(), ".part");
                try {
                    MessageDigest digest = sha256();
                    try (InputStream in = url.openStream();
                         OutputStream out = new DigestOutputStream(Files.newOutputStream(tmp), digest)) {
                        in.transferTo(out);
                    }
                    String hash = HexFormat.of().formatHex(digest.digest());
                    if (!hash.equalsIgnoreCase(e.sha256())) {
                        throw new IOException("checksum mismatch for " + e.file());
                    }
                    try {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException ex) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(tmp);
                }
            }
        }
    }

    static Path cacheRoot() {
        String configured = System.getProperty("occjfx.natives.cache");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("OCCJFX_NATIVES_CACHE");
        }
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath();
        }
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path root;
        if (os.startsWith("windows")) {
            String local = System.getenv("LOCALAPPDATA");
            root = local != null ? Path.of(local) : Path.of(home, "AppData", "Local");
        } else if (os.startsWith("mac")) {
            root = Path.of(home, "Library", "Caches");
        } else {
            String xdg = System.getenv("XDG_CACHE_HOME");
            root = xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(home, ".cache");
        }
        Path dir = root.resolve("occjfx").resolve("natives");
        try {
            Files.createDirectories(dir);
            if (Files.isWritable(dir)) {
                return dir;
            }
        } catch (IOException | SecurityException ignored) {
            // fall back to the temp directory below
        }
        return Path.of(System.getProperty("java.io.tmpdir"), "occjfx-" + System.getProperty("user.name"), "natives");
    }

    private static URL resource(String name) {
        URL url = null;
        ClassLoader own = NativeLoader.class.getClassLoader();
        if (own != null) {
            url = own.getResource(name);
        }
        if (url == null) {
            ClassLoader context = Thread.currentThread().getContextClassLoader();
            if (context != null && context != own) {
                url = context.getResource(name);
            }
        }
        if (url == null) {
            url = ClassLoader.getSystemResource(name);
        }
        return url;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
