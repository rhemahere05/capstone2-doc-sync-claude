package docsync.domain;

import java.util.Objects;

public record MarkerPair(String start, String end) {

    public MarkerPair {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.isBlank() || end.isBlank() || start.equals(end)
                || containsLineBreak(start) || containsLineBreak(end)) {
            throw new InvalidValueException("Invalid marker pair");
        }
    }

    private static boolean containsLineBreak(String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
    }
}
