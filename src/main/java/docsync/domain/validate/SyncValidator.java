package docsync.domain.validate;

import docsync.domain.DocumentSnapshot;
import docsync.domain.RepoPath;
import docsync.domain.RepositorySnapshot;
import docsync.domain.SyncPlan;
import docsync.domain.SyncRequest;
import docsync.domain.Violation;
import docsync.domain.markers.DocumentLayout;
import docsync.domain.markers.MarkerParseException;
import docsync.domain.markers.MarkerParser;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.redact.RedactionLimitException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public final class SyncValidator {

    private final MarkerParser markerParser;
    private final LayeredRedactor redactor;

    public SyncValidator(MarkerParser markerParser, LayeredRedactor redactor) {
        this.markerParser = Objects.requireNonNull(markerParser, "markerParser");
        this.redactor = Objects.requireNonNull(redactor, "redactor");
    }

    public List<Violation> validateRequest(SyncRequest request, RepositorySnapshot repository) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(repository, "repository");
        List<Violation> violations = new ArrayList<>();
        if (request.apply()) {
            violations.add(new Violation(Violation.Code.INVALID_ARGUMENT,
                    "Apply mode is not available yet"));
        }
        if (request.target().isPresent()
                && !repository.markdownPaths().contains(request.target().get())) {
            violations.add(new Violation(Violation.Code.INVALID_PATH,
                    "The requested target is not an eligible Markdown file"));
        }
        return List.copyOf(violations);
    }

    public List<Violation> validatePlan(SyncPlan plan) {
        Objects.requireNonNull(plan, "plan");
        List<Violation> violations = new ArrayList<>();
        byte[] original = plan.originalContent();
        byte[] planned = plan.content();
        if (!plan.expected().equals(docsync.domain.Sha256.digest(original))) {
            violations.add(new Violation(Violation.Code.INVALID_DOCUMENT,
                    "The source document digest does not match the plan"));
            return List.copyOf(violations);
        }

        DocumentLayout originalLayout;
        DocumentLayout plannedLayout;
        try {
            originalLayout = markerParser.parse(original, plan.markers());
            plannedLayout = markerParser.parse(planned, plan.markers());
        } catch (MarkerParseException exception) {
            return List.of(new Violation(Violation.Code.INVALID_MARKERS,
                    "The source or planned document has invalid markers"));
        }

        if (originalLayout.markerSpan().isEmpty() || plannedLayout.markerSpan().isEmpty()) {
            violations.add(new Violation(Violation.Code.INVALID_MARKERS,
                    "The source and planned document must contain one marker pair"));
            return List.copyOf(violations);
        }

        DocumentLayout.MarkerSpan before = originalLayout.markerSpan().orElseThrow();
        DocumentLayout.MarkerSpan after = plannedLayout.markerSpan().orElseThrow();
        if (!outsideBytesEqual(original, before, planned, after)) {
            violations.add(new Violation(Violation.Code.INVALID_DOCUMENT,
                    "Bytes outside the managed section changed"));
        }
        if (!Arrays.equals(plannedLayout.sectionBytes(), plan.newSection())) {
            violations.add(new Violation(Violation.Code.INVALID_DOCUMENT,
                    "Planned section does not match the validated section"));
        }
        if (!hasIssueKey(plannedLayout.sectionBytes(), plan.issueKey().value())) {
            violations.add(new Violation(Violation.Code.INVALID_DOCUMENT,
                    "Planned section is not bound to the requested issue key"));
        }

        try {
            String section = new String(plannedLayout.sectionBytes(), StandardCharsets.UTF_8);
            if (!redactor.scan(section).isEmpty()) {
                violations.add(new Violation(Violation.Code.SECRET_FOUND,
                        "Rendered content contains a secret"));
            }
        } catch (RedactionLimitException exception) {
            violations.add(new Violation(Violation.Code.SECRET_FOUND,
                    "Rendered content exceeds redaction scan limits"));
        }
        return List.copyOf(violations);
    }

    private static boolean outsideBytesEqual(
            byte[] before, DocumentLayout.MarkerSpan beforeSpan,
            byte[] after, DocumentLayout.MarkerSpan afterSpan) {
        byte[] beforePrefix = Arrays.copyOfRange(before, 0, beforeSpan.startLineEnd());
        byte[] afterPrefix = Arrays.copyOfRange(after, 0, afterSpan.startLineEnd());
        byte[] beforeSuffix = Arrays.copyOfRange(before, beforeSpan.endMarkerStart(), before.length);
        byte[] afterSuffix = Arrays.copyOfRange(after, afterSpan.endMarkerStart(), after.length);
        return Arrays.equals(beforePrefix, afterPrefix) && Arrays.equals(beforeSuffix, afterSuffix);
    }

    private static boolean hasIssueKey(byte[] sectionBytes, String issueKey) {
        String section = new String(sectionBytes, StandardCharsets.UTF_8);
        String firstLine = section.split("\\r\\n|\\n|\\r", -1)[0];
        return firstLine.startsWith("## " + issueKey + ":");
    }
}
