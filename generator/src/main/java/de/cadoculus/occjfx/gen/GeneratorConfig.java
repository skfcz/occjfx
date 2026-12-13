package de.cadoculus.occjfx.gen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generator configuration, read from a simple line based file. Each non-empty line not starting
 * with {@code #} has the form {@code key value [value...]}. Values may reference environment
 * variables as {@code ${NAME}} or {@code ${NAME:-default}}; relative paths are resolved against the
 * directory of the configuration file.
 *
 * <pre>
 * include-dir   ${OCCT_INCLUDE_DIR}      # -I for clang, also used to find headers of classes
 * source-root   /path/to/OCCT/src        # declarations are only taken from files below a root
 * clang-arg     -DFOO                    # additional clang argument
 * class         gp_Pnt BRepPrimAPI_*     # classes to bind (glob, matched against header names)
 * enum          TopAbs_*                 # enums to bind in addition to the referenced ones
 * exclude-class *_Hasher
 * exclude-method gp_Trsf::GetRotation    # Class::Method glob
 * auto-bases    true                     # bind base classes of bound classes too
 * java-package  de.cadoculus.occjfx.occt
 * library-name  occjfx
 * </pre>
 */
public final class GeneratorConfig {

    final List<Path> includeDirs = new ArrayList<>();
    final List<String> sourceRoots = new ArrayList<>();
    final List<String> clangArgs = new ArrayList<>();
    final List<String> classPatterns = new ArrayList<>();
    final List<String> enumPatterns = new ArrayList<>();
    final List<String> excludeClassPatterns = new ArrayList<>();
    final List<String> excludeMethodPatterns = new ArrayList<>();
    boolean autoBases = true;
    String javaPackage = "de.cadoculus.occjfx.occt";
    String libraryName = "occjfx";
    String cPrefix = "occ";

    private static final Pattern VAR = Pattern.compile("\\$\\{([A-Za-z0-9_]+)(:-([^}]*))?}");

    public static GeneratorConfig load(Path file) throws IOException {
        GeneratorConfig cfg = new GeneratorConfig();
        Path base = file.toAbsolutePath().getParent();
        int lineNo = 0;
        for (String raw : Files.readAllLines(file)) {
            lineNo++;
            String line = raw;
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = expand(line.trim(), file, lineNo);
            if (line.isEmpty()) continue;
            String[] tok = line.split("\\s+");
            String key = tok[0];
            List<String> vals = List.of(tok).subList(1, tok.length);
            switch (key) {
                case "include-dir" -> vals.forEach(v -> cfg.includeDirs.add(base.resolve(v).normalize()));
                case "source-root" -> vals.forEach(v -> cfg.sourceRoots.add(base.resolve(v).normalize().toString()));
                case "clang-arg" -> cfg.clangArgs.addAll(vals);
                case "class" -> cfg.classPatterns.addAll(vals);
                case "enum" -> cfg.enumPatterns.addAll(vals);
                case "exclude-class" -> cfg.excludeClassPatterns.addAll(vals);
                case "exclude-method" -> cfg.excludeMethodPatterns.addAll(vals);
                case "auto-bases" -> cfg.autoBases = Boolean.parseBoolean(vals.getFirst());
                case "java-package" -> cfg.javaPackage = vals.getFirst();
                case "library-name" -> cfg.libraryName = vals.getFirst();
                case "c-prefix" -> cfg.cPrefix = vals.getFirst();
                default -> throw new IllegalArgumentException(file + ":" + lineNo + ": unknown key '" + key + "'");
            }
        }
        if (cfg.includeDirs.isEmpty()) {
            throw new IllegalArgumentException(file + ": no include-dir configured");
        }
        // declarations from the include dirs themselves are always accepted
        cfg.includeDirs.forEach(d -> cfg.sourceRoots.add(d.toString()));
        return cfg;
    }

    private static String expand(String s, Path file, int lineNo) {
        Matcher m = VAR.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String v = System.getenv(m.group(1));
            if (v == null || v.isEmpty()) v = System.getProperty(m.group(1));
            if (v == null || v.isEmpty()) v = m.group(3);
            if (v == null) {
                throw new IllegalArgumentException(file + ":" + lineNo + ": environment variable " + m.group(1) + " not set");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(v));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Glob match supporting {@code *} and {@code ?}. */
    static boolean glob(String pattern, String text) {
        StringBuilder re = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> re.append(".*");
                case '?' -> re.append('.');
                default -> re.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return text.matches(re.toString());
    }

    static boolean anyGlob(List<String> patterns, String text) {
        for (String p : patterns) if (glob(p, text)) return true;
        return false;
    }

    boolean isClassSelected(String name) {
        return anyGlob(classPatterns, name) && !anyGlob(excludeClassPatterns, name);
    }

    boolean isClassExcluded(String name) {
        return anyGlob(excludeClassPatterns, name);
    }

    boolean isMethodExcluded(String className, String method) {
        return anyGlob(excludeMethodPatterns, className + "::" + method);
    }

    public List<Path> getIncludeDirs() { return includeDirs; }
    public String getJavaPackage() { return javaPackage; }
    public String getLibraryName() { return libraryName; }
    public String getCPrefix() { return cPrefix; }
}
