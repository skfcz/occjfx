package de.cadoculus.occjfx.gen.emit;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** All classes and enums of one OCCT package: emitted as one C header/source pair. */
public final class BoundPackage {
    private final String name;
    private final String javaPackage;
    private final List<BoundClass> classes = new ArrayList<>();
    private final List<BoundEnum> enums = new ArrayList<>();
    private final Set<String> cppIncludes = new TreeSet<>();

    BoundPackage(String name, String javaPackage) {
        this.name = name;
        this.javaPackage = javaPackage;
    }

    public String getName() { return name; }
    public String getJavaPackage() { return javaPackage; }
    public List<BoundClass> getClasses() { return classes; }
    public List<BoundEnum> getEnums() { return enums; }
    /** OCCT headers the C++ shim of this package needs. */
    public Set<String> getCppIncludes() { return cppIncludes; }
}
