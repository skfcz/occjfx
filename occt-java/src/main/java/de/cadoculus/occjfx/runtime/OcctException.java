package de.cadoculus.occjfx.runtime;

/** A C++ exception (usually a {@code Standard_Failure}) raised by an OpenCascade call. */
public class OcctException extends RuntimeException {

    private final String occtType;

    public OcctException(String occtType, String message) {
        super(occtType == null || occtType.isEmpty() || occtType.equals(message) ? message : occtType + ": " + message);
        this.occtType = occtType;
    }

    /** Dynamic C++ type of the exception, e.g. {@code Standard_ConstructionError}. */
    public String getOcctType() {
        return occtType;
    }
}
