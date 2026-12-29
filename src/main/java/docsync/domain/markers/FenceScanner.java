package docsync.domain.markers;

import java.util.List;
import java.util.Objects;

public final class FenceScanner {

    public boolean[] fencedLines(List<String> lines) {
        Objects.requireNonNull(lines, "lines");
        boolean[] fenced = new boolean[lines.size()];
        char delimiter = 0;
        int openingLength = 0;

        for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
            String line = Objects.requireNonNull(lines.get(lineNumber), "line");
            Fence fence = findFence(line);
            if (delimiter != 0) {
                fenced[lineNumber] = true;
                if (fence != null && fence.delimiter() == delimiter
                        && fence.length() >= openingLength && fence.trailing().isBlank()) {
                    delimiter = 0;
                    openingLength = 0;
                }
            } else if (fence != null && fence.length() >= 3
                    && (fence.delimiter() != '`' || fence.trailing().indexOf('`') < 0)) {
                fenced[lineNumber] = true;
                delimiter = fence.delimiter();
                openingLength = fence.length();
            }
        }

        if (delimiter != 0) {
            throw new MarkerParseException("Unclosed fenced code block");
        }
        return fenced;
    }

    private static Fence findFence(String line) {
        int index = 0;
        while (index < line.length() && index < 4 && line.charAt(index) == ' ') {
            index++;
        }
        if (index > 3 || index >= line.length()) {
            return null;
        }
        char delimiter = line.charAt(index);
        if (delimiter != '`' && delimiter != '~') {
            return null;
        }
        int runStart = index;
        while (index < line.length() && line.charAt(index) == delimiter) {
            index++;
        }
        return new Fence(delimiter, index - runStart, line.substring(index));
    }

    private record Fence(char delimiter, int length, String trailing) {
    }
}
