package docsync.port;

public final class RepositoryAccessFailure extends RuntimeException {

    public RepositoryAccessFailure(String operation, Throwable cause) {
        super(operation, cause);
    }
}
