package docsync.domain.render;

import docsync.domain.MarkerPair;
import docsync.domain.Violation;
import docsync.domain.issue.JiraIssue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class SectionRenderer {

    private final AcceptanceCriteriaSplitter acceptanceCriteriaSplitter;

    public SectionRenderer() {
        this(new AcceptanceCriteriaSplitter());
    }

    public SectionRenderer(AcceptanceCriteriaSplitter acceptanceCriteriaSplitter) {
        this.acceptanceCriteriaSplitter =
                Objects.requireNonNull(acceptanceCriteriaSplitter, "acceptanceCriteriaSplitter");
    }

    public String render(JiraIssue issue, MarkerPair markers) {
        Objects.requireNonNull(issue, "issue");
        Objects.requireNonNull(markers, "markers");
        requireField(issue.summary(), "summary");
        requireField(issue.status(), "status");
        requireField(issue.description(), "description");
        rejectMarkerLines(issue, markers);

        String description = normalizedText(issue.description());
        String acceptanceCriteria;
        Optional<String> fieldCriteria = issue.acceptanceCriteria()
                .map(SectionRenderer::normalizedText)
                .filter(value -> !value.isBlank());
        if (fieldCriteria.isPresent()) {
            acceptanceCriteria = fieldCriteria.get();
        } else {
            AcceptanceCriteriaSplitter.SplitDescription split =
                    acceptanceCriteriaSplitter.split(description);
            description = split.description();
            acceptanceCriteria = split.acceptanceCriteria()
                    .filter(value -> !value.isBlank())
                    .orElse("Not provided in Jira.");
        }

        String issueType = issue.issueType()
                .map(SectionRenderer::normalizedText)
                .filter(value -> !value.isBlank())
                .orElse("Not provided in Jira.");
        StringBuilder section = new StringBuilder();
        section.append("## ").append(issue.key()).append(": ")
                .append(singleLine(issue.summary()).replace("<", "&lt;")).append("\n\n")
                .append("- **Status:** ").append(singleLine(issue.status())).append("\n")
                .append("- **Issue type:** ").append(singleLine(issueType)).append("\n\n")
                .append("### Description\n\n")
                .append(fenced(description)).append("\n\n")
                .append("### Acceptance criteria\n\n");
        if ("Not provided in Jira.".equals(acceptanceCriteria)) {
            section.append(acceptanceCriteria);
        } else {
            section.append(fenced(acceptanceCriteria));
        }
        return section.toString();
    }

    private static void requireField(String value, String field) {
        if (value.isBlank()) {
            throw new IssueRenderException(Violation.Code.MISSING_FIELD,
                    "Required Jira field is missing: " + field);
        }
    }

    private static void rejectMarkerLines(JiraIssue issue, MarkerPair markers) {
        List<String> fields = List.of(
                issue.summary(), issue.status(), issue.description(),
                issue.issueType().orElse(""), issue.acceptanceCriteria().orElse(""));
        for (String field : fields) {
            String normalized = field.replace("\r\n", "\n").replace('\r', '\n');
            for (String line : normalized.split("\n", -1)) {
                if (line.equals(markers.start()) || line.equals(markers.end())) {
                    throw new IssueRenderException(Violation.Code.INVALID_MARKERS,
                            "Jira text contains a managed marker line");
                }
            }
        }
    }

    private static String fenced(String value) {
        String text = normalizedText(value);
        int longestRun = longestBacktickRun(text);
        String fence = "`".repeat(Math.max(3, longestRun + 1));
        return fence + "\n" + text + "\n" + fence;
    }

    private static int longestBacktickRun(String value) {
        int longest = 0;
        int current = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '`') {
                current++;
                longest = Math.max(longest, current);
            } else {
                current = 0;
            }
        }
        return longest;
    }

    private static String normalizedText(String value) {
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        int end = normalized.length();
        while (end > 0 && normalized.charAt(end - 1) == '\n') {
            end--;
        }
        return normalized.substring(0, end);
    }

    private static String singleLine(String value) {
        return value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
    }
}
