package docsync.domain;

import java.util.Objects;
import java.util.regex.Pattern;

public record IssueKey(String value) {

    private static final Pattern FORMAT = Pattern.compile("[A-Z][A-Z0-9_]+-[0-9]+");

    public IssueKey {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidValueException("Invalid issue key");
        }
    }

    public static IssueKey of(String value) {
        return new IssueKey(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
