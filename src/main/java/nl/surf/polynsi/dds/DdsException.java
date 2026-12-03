package nl.surf.polynsi.dds;

/*
 * A DDS request that gets an HTTP error status and an `error` element.
 */
public class DdsException extends RuntimeException {

    private final int status;

    public DdsException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
