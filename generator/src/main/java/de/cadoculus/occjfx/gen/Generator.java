package de.cadoculus.occjfx.gen;

import freemarker.template.Configuration;
import freemarker.template.DefaultObjectWrapperBuilder;
import freemarker.template.Template;
import freemarker.template.TemplateExceptionHandler;
import de.cadoculus.occjfx.gen.clang.LibClang;
import de.cadoculus.occjfx.gen.emit.*;
import de.cadoculus.occjfx.gen.model.ApiModel;
import de.cadoculus.occjfx.gen.parse.HeaderParser;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/**
 * Command line entry point: parses the configured OCCT headers with libclang, builds the binding
 * model and renders the FreeMarker templates into a C/C++ shim and Java FFM wrapper sources.
 *
 * <pre>
 * java --enable-native-access=ALL-UNNAMED -jar occjfx-generator.jar \
 *      --config bindings.conf --native-out native/generated --java-out occt-java/src/generated/java \
 *      [--libclang /usr/lib64/libclang.so] [--templates dir] [--report report.txt]
 * </pre>
 */
public final class Generator {

    private final GeneratorConfig config;
    private final Configuration fm;
    private int written;
    private int unchanged;

    public Generator(GeneratorConfig config, Path templateOverrideDir) throws IOException {
        this.config = config;
        fm = new Configuration(Configuration.VERSION_2_3_34);
        if (templateOverrideDir != null) {
            fm.setTemplateLoader(new freemarker.cache.MultiTemplateLoader(new freemarker.cache.TemplateLoader[]{
                    new freemarker.cache.FileTemplateLoader(templateOverrideDir.toFile()),
                    new freemarker.cache.ClassTemplateLoader(Generator.class, "/templates")}));
        } else {
            fm.setClassForTemplateLoading(Generator.class, "/templates");
        }
        fm.setDefaultEncoding("UTF-8");
        fm.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        fm.setLogTemplateExceptions(false);
        fm.setWrapUncheckedExceptions(true);
        fm.setFallbackOnNullLoopVariable(false);
        fm.setObjectWrapper(new DefaultObjectWrapperBuilder(Configuration.VERSION_2_3_34).build());
    }

    /** Headers of the include directories matching the class and enum patterns. */
    List<String> selectHeaders() throws IOException {
        Set<String> headers = new TreeSet<>();
        List<String> patterns = new ArrayList<>(config.classPatterns);
        patterns.addAll(config.enumPatterns);
        for (Path dir : config.includeDirs) {
            try (Stream<Path> files = Files.list(dir)) {
                files.map(p -> p.getFileName().toString())
                        .filter(f -> f.endsWith(".hxx"))
                        .filter(f -> {
                            String base = f.substring(0, f.length() - 4);
                            return GeneratorConfig.anyGlob(patterns, base) && !config.isClassExcluded(base);
                        })
                        .forEach(headers::add);
            }
        }
        return new ArrayList<>(headers);
    }

    public ApiModel parse(LibClang clang, Path workDir) throws IOException {
        List<String> headers = selectHeaders();
        if (headers.isEmpty()) throw new IOException("no headers match the configured class patterns");
        List<String> args = new ArrayList<>();
        for (Path d : config.includeDirs) args.add("-I" + d);
        args.addAll(config.clangArgs);
        System.out.println("[occjfx] parsing " + headers.size() + " headers with libclang");
        HeaderParser parser = new HeaderParser(clang, config.sourceRoots);
        ApiModel model = parser.parse(headers, args, workDir);
        System.out.println("[occjfx] model: " + model.getClasses().size() + " classes, "
                + model.getEnums().size() + " enums");
        return model;
    }

    public Binding bind(ApiModel model) {
        Binder.Selection sel = new Binder.Selection() {
            public boolean classSelected(String n) { return config.isClassSelected(n); }
            public boolean classExcluded(String n) { return config.isClassExcluded(n); }
            public boolean enumSelected(String n) { return GeneratorConfig.anyGlob(config.enumPatterns, n); }
            public boolean methodExcluded(String c, String m) { return config.isMethodExcluded(c, m); }
            public boolean autoBases() { return config.autoBases; }
        };
        Binding b = new Binder(model, sel, config.javaPackage, config.libraryName, config.cPrefix).bind();
        System.out.println("[occjfx] binding: " + b.getClasses().size() + " classes, " + b.getEnums().size()
                + " enums, " + b.getFunctionCount() + " functions, " + b.getSkipped().size() + " skipped");
        return b;
    }

    /** Renders all templates. */
    public void emit(Binding b, Path nativeOut, Path javaOut, Path report) throws IOException {
        // ---- C / C++ layer
        Map<String, Object> root = new HashMap<>();
        root.put("b", b);
        render("c/types_h.ftl", root, nativeOut.resolve(b.getLibraryName() + "_types.h"));
        render("c/runtime_h.ftl", root, nativeOut.resolve(b.getLibraryName() + "_runtime.h"));
        render("c/runtime_cpp.ftl", root, nativeOut.resolve(b.getLibraryName() + "_runtime.cpp"));
        render("c/sources_cmake.ftl", root, nativeOut.resolve(b.getLibraryName() + "_sources.cmake"));
        render("c/umbrella_h.ftl", root, nativeOut.resolve(b.getLibraryName() + ".h"));
        for (BoundPackage p : b.getPackages()) {
            Map<String, Object> m = new HashMap<>(root);
            m.put("pkg", p);
            render("c/package_h.ftl", m, nativeOut.resolve(b.getLibraryName() + "_" + p.getName() + ".h"));
            render("c/package_cpp.ftl", m, nativeOut.resolve(b.getLibraryName() + "_" + p.getName() + ".cpp"));
        }
        // ---- Java layer
        for (BoundClass c : b.getClasses()) {
            Map<String, Object> m = new HashMap<>(root);
            m.put("cls", c);
            render("java/class.ftl", m, javaFile(javaOut, c.getJavaPackage(), c.getName()));
        }
        for (BoundEnum e : b.getEnums()) {
            Map<String, Object> m = new HashMap<>(root);
            m.put("en", e);
            render("java/enum.ftl", m, javaFile(javaOut, e.getJavaPackage(), e.getName()));
        }
        render("java/library.ftl", root, javaFile(javaOut, b.getJavaPackage(), "OcctLibrary"));
        if (report != null) render("report.ftl", root, report);
        removeStale(nativeOut, javaOut, b);
        System.out.println("[occjfx] wrote " + written + " files (" + unchanged + " unchanged)");
    }

    private final Set<Path> produced = new HashSet<>();

    private static Path javaFile(Path javaOut, String pkg, String name) {
        return javaOut.resolve(pkg.replace('.', '/')).resolve(name + ".java");
    }

    private void render(String template, Map<String, Object> model, Path out) throws IOException {
        Template t = fm.getTemplate(template);
        StringWriter sw = new StringWriter();
        try {
            t.process(model, sw);
        } catch (freemarker.template.TemplateException e) {
            throw new IOException("template " + template + " failed for " + out + ": " + e.getMessage(), e);
        }
        produced.add(out.toAbsolutePath().normalize());
        byte[] data = sw.toString().getBytes(StandardCharsets.UTF_8);
        if (Files.exists(out) && Arrays.equals(Files.readAllBytes(out), data)) {
            unchanged++;
            return; // keep timestamps: avoids needless native / Java rebuilds
        }
        Files.createDirectories(out.getParent());
        Files.write(out, data);
        written++;
    }

    /** Deletes generated files of classes that are no longer bound. */
    private void removeStale(Path nativeOut, Path javaOut, Binding b) throws IOException {
        List<Path> roots = new ArrayList<>();
        if (Files.isDirectory(nativeOut)) roots.add(nativeOut);
        Path javaRoot = javaOut.resolve(b.getJavaPackage().replace('.', '/'));
        if (Files.isDirectory(javaRoot)) roots.add(javaRoot);
        for (Path r : roots) {
            try (Stream<Path> s = Files.walk(r)) {
                for (Path p : s.filter(Files::isRegularFile).filter(f -> !f.toString().contains("/.work/")).toList()) {
                    String fn = p.getFileName().toString();
                    boolean ours = r == nativeOut ? fn.startsWith(b.getLibraryName()) : fn.endsWith(".java");
                    if (ours && !produced.contains(p.toAbsolutePath().normalize())) {
                        Files.delete(p);
                        System.out.println("[occjfx] removed stale " + p);
                    }
                }
            }
        }
    }

    // ---- main ----------------------------------------------------------------------------------

    public static void main(String[] argv) throws Exception {
        Map<String, String> opt = new HashMap<>();
        for (int i = 0; i < argv.length; i++) {
            String a = argv[i];
            if (!a.startsWith("--") || i + 1 >= argv.length) usage("bad argument: " + a);
            opt.put(a.substring(2), argv[++i]);
        }
        if (!opt.containsKey("config") || !opt.containsKey("native-out") || !opt.containsKey("java-out")) {
            usage("missing required option");
        }
        GeneratorConfig cfg = GeneratorConfig.load(Path.of(opt.get("config")));
        String lib = opt.getOrDefault("libclang", System.getenv("LIBCLANG_PATH"));
        if (lib == null || lib.isBlank()) lib = "/usr/lib64/libclang.so";
        Path nativeOut = Path.of(opt.get("native-out")).toAbsolutePath();
        Path javaOut = Path.of(opt.get("java-out")).toAbsolutePath();
        Path templates = opt.containsKey("templates") ? Path.of(opt.get("templates")) : null;
        Path report = opt.containsKey("report") ? Path.of(opt.get("report")) : nativeOut.resolve("binding-report.txt");

        Generator g = new Generator(cfg, templates);
        LibClang clang = new LibClang(Path.of(lib));
        ApiModel model = g.parse(clang, nativeOut.resolve(".work"));
        if (!model.getDiagnostics().isEmpty() && !"true".equals(opt.get("ignore-errors"))) {
            model.getDiagnostics().stream().limit(20).forEach(d -> System.err.println("  " + d));
            throw new IllegalStateException("header parsing failed (pass --ignore-errors true to continue)");
        }
        Binding b = g.bind(model);
        g.emit(b, nativeOut, javaOut, report);
    }

    private static void usage(String msg) {
        System.err.println(msg);
        System.err.println("usage: Generator --config FILE --native-out DIR --java-out DIR "
                + "[--libclang LIB] [--templates DIR] [--report FILE] [--ignore-errors true]");
        System.exit(2);
    }
}
