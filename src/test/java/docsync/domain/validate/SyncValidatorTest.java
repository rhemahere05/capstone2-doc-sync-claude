package docsync.domain.validate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.DocumentSnapshot;
import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.RepoPath;
import docsync.domain.RepositorySnapshot;
import docsync.domain.Sha256;
import docsync.domain.SyncPlan;
import docsync.domain.SyncRequest;
import docsync.domain.Violation;
import docsync.domain.issue.JiraIssue;
import docsync.domain.markers.MarkerParser;
import docsync.domain.plan.ManagedSectionPlanner;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.render.SectionRenderer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SyncValidatorTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");

    @Test
    void acceptsPlanWithExactMarkersAndBytePreservedOutsideContent() {
        SyncPlan plan = plan("Safe description");
        SyncValidator validator = validator("SYNTHETIC-TOKEN");

        assertTrue(validator.validatePlan(plan).isEmpty());
    }

    @Test
    void rejectsAnyChangeOutsideTheManagedSection() {
        SyncPlan original = plan("Safe description");
        byte[] altered = new String(original.content(), StandardCharsets.UTF_8)
                .replace("prefix", "changed")
                .getBytes(StandardCharsets.UTF_8);
        SyncPlan tampered = new SyncPlan(
                original.path(), original.expected(), altered, original.originalContent(),
                original.newSection(), original.markers(), original.issueKey(), original.changeLabel());

        List<Violation> violations = validator("SYNTHETIC-TOKEN").validatePlan(tampered);

        assertTrue(violations.stream().anyMatch(
                violation -> violation.code() == Violation.Code.INVALID_DOCUMENT));
    }

    @Test
    void secretInRenderedSectionBlocksValidation() {
        SyncPlan plan = plan("Description contains SYNTHETIC-SECRET-CANARY.");

        List<Violation> violations = validator("SYNTHETIC-SECRET-CANARY").validatePlan(plan);

        assertTrue(violations.stream().anyMatch(
                violation -> violation.code() == Violation.Code.SECRET_FOUND));
        assertFalse(violations.toString().contains("SYNTHETIC-SECRET-CANARY"));
    }

    @Test
    void requestRejectsTargetOutsideEligibleMarkdownInventory() {
        SyncRequest request = new SyncRequest(Path.of("."), IssueKey.of("DOCS-12"),
                Optional.of(RepoPath.of("missing.md")), MARKERS, false);
        SyncValidator validator = validator("SYNTHETIC-TOKEN");

        assertTrue(validator.validateRequest(request,
                new RepositorySnapshot(List.of(RepoPath.of("present.md"))))
                .stream().anyMatch(violation -> violation.code() == Violation.Code.INVALID_PATH));
    }

    private static SyncPlan plan(String description) {
        byte[] source = bytes("prefix\n" + MARKERS.start() + "\n"
                + MARKERS.end() + "\nsuffix\n");
        DocumentSnapshot document =
                new DocumentSnapshot(RepoPath.of("docs/issue.md"), source, Sha256.digest(source));
        JiraIssue issue = new JiraIssue(IssueKey.of("DOCS-12"), "A summary", "Open",
                description, Optional.of("Story"), Optional.of("A criterion"));
        return new ManagedSectionPlanner(new MarkerParser(), new SectionRenderer())
                .plan(document, issue, MARKERS);
    }

    private static SyncValidator validator(String token) {
        return new SyncValidator(new MarkerParser(), new LayeredRedactor(token));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
