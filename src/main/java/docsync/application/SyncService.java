package docsync.application;

import docsync.domain.DocumentSnapshot;
import docsync.domain.FailureKind;
import docsync.domain.JiraFetchResult;
import docsync.domain.NoOpReason;
import docsync.domain.RepositorySnapshot;
import docsync.domain.SyncOutcome;
import docsync.domain.SyncPlan;
import docsync.domain.SyncRequest;
import docsync.domain.Violation;
import docsync.domain.markers.DocumentLayout;
import docsync.domain.markers.MarkerParseException;
import docsync.domain.markers.MarkerParser;
import docsync.domain.plan.ManagedSectionPlanner;
import docsync.domain.plan.PlanningException;
import docsync.domain.preview.DiffLimitException;
import docsync.domain.preview.UnifiedDiffRenderer;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.render.IssueRenderException;
import docsync.domain.render.SectionRenderer;
import docsync.domain.validate.SyncValidator;
import docsync.port.JiraReadPort;
import docsync.port.DocumentWritePort;
import docsync.port.RepositoryAccessFailure;
import docsync.port.RepositoryInspectionPort;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class SyncService implements AutoCloseable {

    private final RepositoryInspectionPort repository;
    private final JiraReadPort jiraReader;
    private final MarkerParser markerParser;
    private final ManagedSectionPlanner planner;
    private final SyncValidator validator;
    private final UnifiedDiffRenderer diffRenderer;
    private final SectionRenderer sectionRenderer;
    private final DocumentWritePort documentWriter;
    private final LayeredRedactor redactor;

    public SyncService(
            RepositoryInspectionPort repository,
            JiraReadPort jiraReader,
            LayeredRedactor redactor) {
        this(repository, jiraReader, redactor, null);
    }

    public SyncService(
            RepositoryInspectionPort repository,
            JiraReadPort jiraReader,
            LayeredRedactor redactor,
            DocumentWritePort documentWriter) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.jiraReader = Objects.requireNonNull(jiraReader, "jiraReader");
        this.redactor = Objects.requireNonNull(redactor, "redactor");
        this.documentWriter = documentWriter;
        markerParser = new MarkerParser();
        sectionRenderer = new SectionRenderer();
        planner = new ManagedSectionPlanner(markerParser, sectionRenderer);
        validator = new SyncValidator(markerParser, redactor);
        diffRenderer = new UnifiedDiffRenderer(markerParser, redactor);
    }

    public SyncOutcome run(SyncRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.apply() && documentWriter == null) {
            return failed(request, Violation.Code.INVALID_ARGUMENT,
                    "Apply mode is not configured");
        }
        RepositorySnapshot repositorySnapshot;
        try {
            repositorySnapshot = repository.inspect(request.repositoryRoot());
        } catch (IllegalArgumentException | RepositoryAccessFailure exception) {
            return failed(request, Violation.Code.INVALID_PATH, "Repository inspection failed");
        }
        if (repositorySnapshot.markdownPaths().isEmpty()) {
            return new SyncOutcome.NoOp(NoOpReason.EMPTY_REPOSITORY);
        }

        List<DocumentSnapshot> documents;
        try {
            documents = readCandidates(request, repositorySnapshot);
        } catch (RepositorySelectionException exception) {
            return failed(request, exception.code(), exception.getMessage());
        } catch (RepositoryAccessFailure exception) {
            return failed(request, Violation.Code.INVALID_PATH, "Repository document could not be read");
        }
        if (documents.isEmpty()) {
            return new SyncOutcome.NoOp(NoOpReason.NO_MARKED_FILES);
        }
        if (documents.size() > 1) {
            return failed(request, Violation.Code.AMBIGUOUS_TARGET,
                    "More than one Markdown document contains managed markers");
        }

        List<Violation> requestViolations = validator.validateRequest(request, repositorySnapshot);
        if (!requestViolations.isEmpty()) {
            return validationFailed(request, requestViolations);
        }

        JiraFetchResult fetchResult;
        try {
            fetchResult = jiraReader.fetch(request.issueKey());
        } catch (RuntimeException exception) {
            return new SyncOutcome.UnexpectedError();
        }
        if (fetchResult instanceof JiraFetchResult.NotFound notFound) {
            if (notFound.status() == 401) {
                return new SyncOutcome.AuthenticationFailed(Optional.of(request.issueKey()));
            }
            if (notFound.status() == 403 || notFound.status() == 404) {
                return new SyncOutcome.NotFoundOrForbidden(request.issueKey(), notFound.status());
            }
            return new SyncOutcome.TransportFailed(
                    FailureKind.INVALID_RESPONSE, 1, Optional.of(request.issueKey()));
        }
        if (fetchResult instanceof JiraFetchResult.AuthFailed) {
            return new SyncOutcome.AuthenticationFailed(Optional.of(request.issueKey()));
        }
        if (fetchResult instanceof JiraFetchResult.ConfigurationFailed configurationFailed) {
            return failed(request, configurationFailed.code(),
                    "Jira adapter configuration is invalid");
        }
        if (fetchResult instanceof JiraFetchResult.TransportFailed transportFailed) {
            return new SyncOutcome.TransportFailed(transportFailed.kind(),
                    transportFailed.attempts(), Optional.of(request.issueKey()));
        }
        if (!(fetchResult instanceof JiraFetchResult.Found found)) {
            return new SyncOutcome.TransportFailed(
                    FailureKind.INVALID_RESPONSE, 1, Optional.of(request.issueKey()));
        }
        if (!found.issue().key().equals(request.issueKey())) {
            return failed(request, Violation.Code.INVALID_ARGUMENT,
                    "Jira returned an issue with a different key");
        }

        SyncPlan plan;
        try {
            plan = planner.plan(documents.get(0), found.issue(), request.markers());
        } catch (IssueRenderException exception) {
            return failed(request, exception.code(), exception.getMessage());
        } catch (PlanningException exception) {
            return failed(request, Violation.Code.INVALID_MARKERS, exception.getMessage());
        }

        List<Violation> planViolations = validator.validatePlan(plan);
        if (!planViolations.isEmpty()) {
            return validationFailed(request, planViolations);
        }
        if (!plan.changed()) {
            return new SyncOutcome.NoOp(NoOpReason.UNCHANGED);
        }

        try {
            docsync.domain.RedactedText diff = diffRenderer.render(plan);
            DocumentLayout layout = markerParser.parse(plan.originalContent(), plan.markers());
            boolean outsideUnchanged = outsideBytesUnchanged(plan);
            docsync.domain.ChangeReport report = new docsync.domain.ChangeReport(
                    diff,
                    plan.issueKey(), plan.path(), layout.lineEnding(), layout.finalNewline(),
                    outsideUnchanged, plan.changeLabel());
            if (request.apply()) {
                documentWriter.replace(plan.path(), plan.expected(), plan.content());
                return new SyncOutcome.Applied(report);
            }
            return new SyncOutcome.Preview(report);
        } catch (java.io.IOException | SecurityException exception) {
            if (request.apply()) {
                return new SyncOutcome.WriteFailed(plan.path(),
                        redactor.redact("Atomic document replacement failed"));
            }
            return failed(request, Violation.Code.INVALID_PATH,
                    "Document preview could not be prepared");
        } catch (DiffLimitException exception) {
            return failed(request, Violation.Code.INVALID_DOCUMENT, exception.getMessage());
        } catch (MarkerParseException exception) {
            return failed(request, Violation.Code.INVALID_MARKERS,
                    "Preview document markers are invalid");
        }
    }

    @Override
    public void close() {
        jiraReader.close();
    }

    private List<DocumentSnapshot> readCandidates(
            SyncRequest request, RepositorySnapshot repositorySnapshot) {
        if (request.target().isPresent()) {
            List<Violation> violations = validator.validateRequest(
                    new SyncRequest(request.repositoryRoot(), request.issueKey(), request.target(),
                            request.markers(), false),
                    repositorySnapshot);
            if (!violations.isEmpty()) {
                throw new RepositorySelectionException(violations.get(0).code(),
                        "Requested target is not an eligible Markdown file");
            }
            DocumentSnapshot document = repository.read(request.target().get());
            if (!hasMarkers(document, request)) {
                throw new RepositorySelectionException(Violation.Code.INVALID_MARKERS,
                        "Requested target does not contain managed markers");
            }
            return List.of(document);
        }

        List<DocumentSnapshot> marked = new ArrayList<>();
        for (var path : repositorySnapshot.markdownPaths()) {
            DocumentSnapshot document = repository.read(path);
            if (hasMarkers(document, request)) {
                marked.add(document);
            }
        }
        return marked;
    }

    private boolean hasMarkers(DocumentSnapshot document, SyncRequest request) {
        try {
            return markerParser.parse(document.bytes(), request.markers()).markerSpan().isPresent();
        } catch (MarkerParseException exception) {
            throw new RepositorySelectionException(Violation.Code.INVALID_MARKERS,
                    "A Markdown document has invalid markers or encoding");
        }
    }

    private SyncOutcome.ValidationFailed failed(
            SyncRequest request, Violation.Code code, String safeMessage) {
        return validationFailed(request,
                List.of(new Violation(code, safeMessage == null || safeMessage.isBlank()
                        ? "Sync validation failed" : safeMessage)));
    }

    private SyncOutcome.ValidationFailed validationFailed(
            SyncRequest request, List<Violation> violations) {
        return new SyncOutcome.ValidationFailed(violations, Optional.of(request.issueKey()));
    }

    private static boolean outsideBytesUnchanged(SyncPlan plan) {
        byte[] source = plan.originalContent();
        byte[] planned = plan.content();
        DocumentLayout before = new MarkerParser().parse(source, plan.markers());
        DocumentLayout after = new MarkerParser().parse(planned, plan.markers());
        DocumentLayout.MarkerSpan beforeSpan = before.markerSpan().orElseThrow();
        DocumentLayout.MarkerSpan afterSpan = after.markerSpan().orElseThrow();
        return Arrays.equals(Arrays.copyOfRange(source, 0, beforeSpan.startLineEnd()),
                        Arrays.copyOfRange(planned, 0, afterSpan.startLineEnd()))
                && Arrays.equals(Arrays.copyOfRange(source, beforeSpan.endMarkerStart(), source.length),
                        Arrays.copyOfRange(planned, afterSpan.endMarkerStart(), planned.length));
    }

    private static final class RepositorySelectionException extends RuntimeException {
        private final Violation.Code code;

        private RepositorySelectionException(Violation.Code code, String message) {
            super(message);
            this.code = code;
        }

        private Violation.Code code() {
            return code;
        }
    }
}
