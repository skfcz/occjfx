package de.cadoculus.occjfx.fx;

/**
 * An entity under the mouse or in the selection.
 *
 * @param objectId      id returned by {@code display} / {@code displayAttributed}
 * @param subShapeType  the picked face or edge, or {@link SubShapeType#NONE} for the whole object
 *                      (selection mode {@link OcctViewer.SelectionMode#OBJECT})
 * @param subShapeIndex 0-based index of the face / edge within the object (the numbering of
 *                      {@link OcctViewer#setSubShapeRecords}), -1 for the whole object or objects
 *                      without attributes
 * @param record        attribute record of the picked entity, -1 for objects without attributes
 */
public record Pick(int objectId, SubShapeType subShapeType, int subShapeIndex, int record) {

    /** Kind of sub-shape, values are TopAbs_ShapeEnum codes. */
    public enum SubShapeType {
        NONE(-1), FACE(4), EDGE(6);

        final int code;

        SubShapeType(int code) {
            this.code = code;
        }

        static SubShapeType of(int code) {
            return code == 4 ? FACE : code == 6 ? EDGE : NONE;
        }
    }

    static Pick of(int[] info) {
        return info[0] == 0 ? null : new Pick(info[0], SubShapeType.of(info[1]), info[2], info[3]);
    }

    @Override
    public String toString() {
        return "object " + objectId + (subShapeType == SubShapeType.NONE ? ""
                : ", " + subShapeType.name().toLowerCase() + " " + subShapeIndex) + (record >= 0 ? ", record " + record : "");
    }
}
