package docsync.cli;

final class UncaughtExceptionProbe {

    private UncaughtExceptionProbe() {
    }

    public static void main(String[] args) {
        StartupGuard.installUncaughtExceptionHandler();
        throw new IllegalStateException("SYNTHETIC-UNCAUGHT-CANARY");
    }
}
