package docsync.testsupport;

public final class TestSecrets {

    private TestSecrets() {
    }

    public static String canary() {
        return new StringBuilder()
                .append("canary-not-a-")
                .append("real-token-7f3a")
                .toString();
    }
}
