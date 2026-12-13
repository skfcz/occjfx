package de.cadoculus.occjfx.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Result of {@link OcctViewer#checkShaders()}: whether the custom programs compile and link, and
 * the compiler / linker messages.
 *
 * @param ok       true if both programs are usable
 * @param log      the messages as OpenCascade reported them
 * @param messages the messages, assigned to program, stage and line where possible
 */
public record ShaderCheck(boolean ok, String log, List<Message> messages) {

    /** The shader stages of the face and line programs. */
    public enum Stage {
        FACE_VERTEX("Face vertex"), FACE_FRAGMENT("Face fragment"), LINE_VERTEX("Line vertex"),
        LINE_FRAGMENT("Line fragment"), FACE_LINK("Face program"), LINE_LINK("Line program"), UNKNOWN("Shaders");

        private final String label;

        Stage(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** The stage whose source is meant, e.g. the face vertex stage for a face link error. */
        public Stage source() {
            return switch (this) {
                case FACE_LINK -> FACE_VERTEX;
                case LINE_LINK -> LINE_VERTEX;
                default -> this;
            };
        }
    }

    /**
     * One message.
     *
     * @param stage  stage (or program for link errors)
     * @param line   1-based line in the stage source given to {@link OcctShaders#of}, -1 if unknown
     * @param column 1-based column, -1 if unknown
     * @param error  true for errors, false for warnings
     * @param text   the message without location
     */
    public record Message(Stage stage, int line, int column, boolean error, String text) {
        @Override
        public String toString() {
            return stage.label() + (line > 0 ? ":" + line : "") + "  " + text;
        }
    }

    /** "Failed to compile Fragment Shader [occjfx_face_3]" / "Failed to link program object [occjfx_line_2]". */
    private static final Pattern HEADER = Pattern.compile(
            "(Failed to compile|GLSL compilation log|Failed to link|GLSL linker log)\\s*(Vertex|Fragment)?[^\\[]*\\[occjfx_(face|line)_\\d+]");
    /**
     * Locations of the drivers: Mesa "0:12(5): error: ...", NVIDIA "0(12) : error C1008: ...",
     * AMD / Intel "ERROR: 0:12: ...".
     */
    private static final Pattern LOCATION = Pattern.compile(
            "^\\s*(?:(ERROR|WARNING):\\s*)?\\d+(?::(\\d+)(?:\\((\\d+)\\))?|\\((\\d+)\\))\\s*:?\\s*(.*)$");

    static ShaderCheck parse(boolean ok, String log) {
        List<Message> messages = new ArrayList<>();
        Stage stage = Stage.UNKNOWN;
        boolean inLog = false;
        for (String raw : log.split("\\R")) {
            String line = raw.strip();
            Matcher h = HEADER.matcher(line);
            if (h.find()) {
                boolean face = "face".equals(h.group(3));
                boolean link = h.group(1).contains("link");
                if (link) {
                    stage = face ? Stage.FACE_LINK : Stage.LINE_LINK;
                } else {
                    boolean vertex = "Vertex".equals(h.group(2));
                    stage = face ? (vertex ? Stage.FACE_VERTEX : Stage.FACE_FRAGMENT)
                            : (vertex ? Stage.LINE_VERTEX : Stage.LINE_FRAGMENT);
                }
                inLog = true;
                continue;
            }
            if (line.isEmpty() || line.startsWith("TKOpenGl") || !inLog) {
                continue;
            }
            Matcher m = LOCATION.matcher(line);
            if (m.matches()) {
                String lineNo = m.group(2) != null ? m.group(2) : m.group(4);
                String text = m.group(5);
                boolean warning = "WARNING".equals(m.group(1)) || text.toLowerCase().startsWith("warning");
                messages.add(new Message(stage, Integer.parseInt(lineNo),
                        m.group(3) != null ? Integer.parseInt(m.group(3)) : -1, !warning, text));
            } else {
                messages.add(new Message(stage, -1, -1, !line.toLowerCase().startsWith("warning"), line));
            }
        }
        if (!ok && messages.isEmpty()) {
            messages.add(new Message(Stage.UNKNOWN, -1, -1, true, log.isBlank() ? "the shaders cannot be used" : log.strip()));
        }
        return new ShaderCheck(ok, log, List.copyOf(messages));
    }

    /** Number of errors (not warnings). */
    public long errorCount() {
        return messages.stream().filter(Message::error).count();
    }
}
