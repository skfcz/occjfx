package de.cadoculus.occjfx.gen.model;

import java.util.ArrayList;
import java.util.List;

/** A global C++ enumeration. */
public final class EnumDecl {

    /** One enumerator. */
    public static final class Constant {
        private final String name;
        private final long value;
        private final String doc;

        public Constant(String name, long value, String doc) {
            this.name = name;
            this.value = value;
            this.doc = doc;
        }

        public String getName() { return name; }
        public long getValue() { return value; }
        public String getDoc() { return doc; }
    }

    private final String name;
    private final String header;
    private final String doc;
    private final List<Constant> constants = new ArrayList<>();

    public EnumDecl(String name, String header, String doc) {
        this.name = name;
        this.header = header;
        this.doc = doc;
    }

    public String getName() { return name; }
    public String getHeader() { return header; }
    public String getDoc() { return doc; }
    public List<Constant> getConstants() { return constants; }

    public String getPackageName() {
        int i = name.indexOf('_');
        return i > 0 ? name.substring(0, i) : name;
    }
}
