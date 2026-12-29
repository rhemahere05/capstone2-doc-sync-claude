package docsync.domain.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import docsync.domain.Violation;

public final class AcceptanceCriteriaSplitter {

    public SplitDescription split(String description) {
        Objects.requireNonNull(description, "description");
        List<String> lines = splitLines(normalizeLineEndings(description));
        List<Heading> matches = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            Heading heading = heading(lines.get(index), true);
            if (heading != null && isAcceptanceCriteria(heading.text())) {
                matches.add(new Heading(heading.indent(), heading.style(), heading.text(), index));
            }
        }
        if (matches.size() > 1) {
            throw new IssueRenderException(Violation.Code.INVALID_DOCUMENT,
                    "Description has multiple Acceptance criteria headings");
        }
        if (matches.isEmpty()) {
            return new SplitDescription(
                    String.join("\n", trimTrailingBlankLines(lines)), Optional.empty());
        }

        Heading criteriaHeading = matches.get(0);
        int nextHeading = lines.size();
        for (int index = criteriaHeading.lineIndex() + 1; index < lines.size(); index++) {
            Heading candidate = heading(lines.get(index), false);
            if (candidate != null && candidate.indent() == criteriaHeading.indent()
                    && candidate.style().equals(criteriaHeading.style())) {
                nextHeading = index;
                break;
            }
        }
        List<String> descriptionLines = new ArrayList<>(lines.subList(0, criteriaHeading.lineIndex()));
        List<String> criteriaLines =
                new ArrayList<>(lines.subList(criteriaHeading.lineIndex() + 1, nextHeading));
        return new SplitDescription(
                String.join("\n", trimTrailingBlankLines(descriptionLines)),
                Optional.of(String.join("\n", trimTrailingBlankLines(criteriaLines))));
    }

    private static Heading heading(String line, boolean allowPlainAcceptanceHeading) {
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') {
            indent++;
        }
        String content = line.substring(indent);
        String style = "plain";
        int level = 0;
        boolean numbered = false;
        if (content.matches("^h[1-6]\\.\\s+.*")) {
            level = Character.digit(content.charAt(1), 10);
            content = content.substring(4);
            style = "wiki";
        } else if (content.matches("^#{1,6}\\s+.*")) {
            int hashes = 0;
            while (hashes < content.length() && content.charAt(hashes) == '#') {
                hashes++;
            }
            level = hashes;
            content = content.substring(hashes).stripLeading();
            style = "markdown";
        }
        if (content.matches("^\\d+(?:\\.\\d+)*[.)]?\\s+.*")) {
            content = content.replaceFirst("^\\d+(?:\\.\\d+)*[.)]?\\s+", "");
            numbered = true;
        }
        boolean bold = content.startsWith("**") && content.endsWith("**") && content.length() > 4;
        if (bold) {
            content = content.substring(2, content.length() - 2);
        }
        content = content.strip();
        if (content.endsWith(":")) {
            content = content.substring(0, content.length() - 1).stripTrailing();
        }
        if (style.equals("plain") && !numbered && !bold
                && !(allowPlainAcceptanceHeading && isAcceptanceCriteria(content))) {
            return null;
        }
        if (style.equals("plain") && bold && !numbered) {
            style = "bold";
        }
        return new Heading(indent, style + ":" + level + ":" + numbered, content, -1);
    }

    private static boolean isAcceptanceCriteria(String value) {
        return value.toLowerCase(Locale.ROOT).equals("acceptance criteria");
    }

    private static String normalizeLineEndings(String value) {
        return value.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static List<String> splitLines(String value) {
        return new ArrayList<>(List.of(value.split("\n", -1)));
    }

    private static List<String> trimTrailingBlankLines(List<String> lines) {
        int end = lines.size();
        while (end > 0 && lines.get(end - 1).isEmpty()) {
            end--;
        }
        return new ArrayList<>(lines.subList(0, end));
    }

    private record Heading(int indent, String style, String text, int lineIndex) {
    }

    public record SplitDescription(String description, Optional<String> acceptanceCriteria) {
        public SplitDescription {
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(acceptanceCriteria, "acceptanceCriteria");
        }
    }
}
