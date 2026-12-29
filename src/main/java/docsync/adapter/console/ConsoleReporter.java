package docsync.adapter.console;

import docsync.domain.security.StartupSetting;
import docsync.domain.ChangeReport;
import docsync.domain.SyncOutcome;
import docsync.domain.Violation;
import docsync.port.ReportingPort;
import java.util.Objects;

public final class ConsoleReporter implements ReportingPort {

    public ConsoleReporter() {
    }

    public static void reportStartupRefusal(StartupSetting setting) {
        Objects.requireNonNull(setting, "setting");
        System.err.println("Refusing to start: " + setting.propertyName() + " is enabled.");
    }

    @Override
    public void report(SyncOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        if (outcome instanceof SyncOutcome.Preview preview) {
            reportChange("Preview", preview.report());
        } else if (outcome instanceof SyncOutcome.Applied applied) {
            reportChange("Applied", applied.report());
        } else if (outcome instanceof SyncOutcome.NoOp noOp) {
            System.out.println("Nothing to sync: " + noOp.reason() + ".");
        } else if (outcome instanceof SyncOutcome.ValidationFailed validationFailed) {
            String issue = validationFailed.issueKey().map(key -> " for " + key).orElse("");
            Violation.Code code = validationFailed.problems().get(0).code();
            System.err.println("Sync validation failed" + issue + " (status 2): " + code + ".");
        } else if (outcome instanceof SyncOutcome.NotFoundOrForbidden notFound) {
            System.err.println("Jira read for " + notFound.key()
                    + " failed (status " + notFound.status() + ": not found or not permitted).");
        } else if (outcome instanceof SyncOutcome.AuthenticationFailed authenticationFailed) {
            String issue = authenticationFailed.issueKey().map(key -> " for " + key).orElse("");
            System.err.println("Jira read" + issue + " failed (status 401).");
        } else if (outcome instanceof SyncOutcome.TransportFailed transportFailed) {
            String issue = transportFailed.issueKey().map(key -> " for " + key).orElse("");
            System.err.println("Jira read" + issue + " failed (status "
                    + transportFailed.kind() + ", attempts " + transportFailed.attempts() + ").");
        } else if (outcome instanceof SyncOutcome.WriteFailed) {
            System.err.println("Document write failed (status 6).");
        } else if (outcome instanceof SyncOutcome.UnexpectedError) {
            System.err.println("Sync failed unexpectedly (status 70).");
        }
    }

    private static void reportChange(String label, ChangeReport report) {
        System.out.println(label + " for " + report.issueKey() + " at " + report.target()
                + " (" + report.changeLabel() + ").");
        System.out.println("Line endings: " + report.lineEnding()
                + "; final newline: " + (report.finalNewline() ? "present" : "absent")
                + "; outside bytes unchanged: " + (report.outsideBytesUnchanged() ? "yes" : "no") + ".");
        if (!report.text().value().isEmpty()) {
            System.out.print(report.text().value());
        }
    }
}
