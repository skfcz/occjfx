package de.cadoculus.occjfx.gen.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The language independent model of the parsed C++ API: all classes and enums found in the
 * parsed headers (restricted to the configured source roots).
 */
public final class ApiModel {
    private final Map<String, ClassDecl> classes = new LinkedHashMap<>();
    private final Map<String, EnumDecl> enums = new LinkedHashMap<>();
    private final List<String> diagnostics = new ArrayList<>();

    public Map<String, ClassDecl> getClasses() { return classes; }
    public Map<String, EnumDecl> getEnums() { return enums; }
    public List<String> getDiagnostics() { return diagnostics; }

    public ClassDecl classNamed(String name) { return classes.get(name); }

    /** True if the class is (or derives from) the given ancestor. */
    public boolean derivesFrom(String className, String ancestor) {
        ClassDecl c = classes.get(className);
        if (c == null) return false;
        if (c.getName().equals(ancestor)) return true;
        for (String b : c.getBases()) if (derivesFrom(b, ancestor)) return true;
        for (String b : c.getVirtualBases()) if (derivesFrom(b, ancestor)) return true;
        return false;
    }
}
