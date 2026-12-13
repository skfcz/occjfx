package de.cadoculus.occjfx.gen.emit;

/** Escaping of documentation text for the generated languages. */
public final class DocText {

    private DocText() {
    }

    /** Text safe inside a Javadoc comment (HTML escaped, no comment terminator, no unicode escapes). */
    public static String javadoc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("*/", "*&#47;").replace("\\u", "&#92;u").replace("@", "&#64;");
    }

    /** Text safe inside a C block comment. */
    public static String c(String s) {
        if (s == null) return "";
        return s.replace("*/", "* /").replace("/*", "/ *");
    }
}
