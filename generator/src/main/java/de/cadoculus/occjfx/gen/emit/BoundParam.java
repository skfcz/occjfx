package de.cadoculus.occjfx.gen.emit;

/** A parameter of a bound function. */
public final class BoundParam {
    private final String name;
    private final BoundType type;

    BoundParam(String name, BoundType type) {
        this.name = name;
        this.type = type;
    }

    /** Identifier usable in C, C++ and Java. */
    public String getName() { return name; }
    public BoundType getType() { return type; }
}
