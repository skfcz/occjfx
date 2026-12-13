package de.cadoculus.occjfx.gen.emit;

import java.util.ArrayList;
import java.util.List;

/** Root of the data model handed to the FreeMarker templates. */
public final class Binding {

    /** A declaration that could not be bound, with the reason. */
    public record Skip(String owner, String member, String reason) {
        public String getOwner() { return owner; }
        public String getMember() { return member; }
        public String getReason() { return reason; }
    }

    private final String javaPackage;
    private final String libraryName;
    private final String cPrefix;
    final List<BoundPackage> packages = new ArrayList<>();
    final List<BoundClass> classes = new ArrayList<>();
    final List<BoundEnum> enums = new ArrayList<>();
    final List<Skip> skipped = new ArrayList<>();

    Binding(String javaPackage, String libraryName, String cPrefix) {
        this.javaPackage = javaPackage;
        this.libraryName = libraryName;
        this.cPrefix = cPrefix;
    }

    public String getJavaPackage() { return javaPackage; }
    public String getLibraryName() { return libraryName; }
    public String getCPrefix() { return cPrefix; }
    public List<BoundPackage> getPackages() { return packages; }
    public List<BoundClass> getClasses() { return classes; }
    public List<BoundEnum> getEnums() { return enums; }
    public List<Skip> getSkipped() { return skipped; }

    public int getFunctionCount() {
        int n = 0;
        for (BoundClass c : classes) n += c.getConstructors().size() + c.getMethods().size();
        return n;
    }
}
