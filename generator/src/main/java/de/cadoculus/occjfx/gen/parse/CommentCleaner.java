package de.cadoculus.occjfx.gen.parse;

/** Strips C++ comment markers (//!, ///, /** ... *&#47;) from raw doxygen comment text. */
public final class CommentCleaner {

    private CommentCleaner() {
    }

    public static String clean(String raw) {
        if (raw == null || raw.isBlank()) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\\R")) {
            String l = line.strip();
            if (l.startsWith("/**") || l.startsWith("/*!")) l = l.substring(3);
            else if (l.startsWith("/*")) l = l.substring(2);
            if (l.endsWith("*/")) l = l.substring(0, l.length() - 2);
            if (l.startsWith("//!<") || l.startsWith("///<")) l = l.substring(4);
            else if (l.startsWith("//!") || l.startsWith("///")) l = l.substring(3);
            else if (l.startsWith("//")) l = l.substring(2);
            else if (l.startsWith("*")) l = l.substring(1);
            l = l.strip();
            if (l.matches("[-=*/]{5,}")) continue; // separator lines
            sb.append(l).append('\n');
        }
        return sb.toString().strip();
    }
}
