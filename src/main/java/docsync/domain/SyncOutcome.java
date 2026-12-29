package docsync.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public sealed interface SyncOutcome permits SyncOutcome.Preview, SyncOutcome.Applied,
        SyncOutcome.NoOp, SyncOutcome.ValidationFailed, SyncOutcome.NotFoundOrForbidden,
        SyncOutcome.AuthenticationFailed, SyncOutcome.TransportFailed, SyncOutcome.WriteFailed,
        SyncOutcome.UnexpectedError {

    int exitCode();

    record Preview(ChangeReport report) implements SyncOutcome {
        public Preview {
            Objects.requireNonNull(report, "report");
        }

        @Override
        public int exitCode() {
            return 0;
        }
    }

    record Applied(ChangeReport report) implements SyncOutcome {
        public Applied {
            Objects.requireNonNull(report, "report");
        }

        @Override
        public int exitCode() {
            return 0;
        }
    }

    record NoOp(NoOpReason reason) implements SyncOutcome {
        public NoOp {
            Objects.requireNonNull(reason, "reason");
        }

        @Override
        public int exitCode() {
            return 0;
        }
    }

    record ValidationFailed(List<Violation> problems, Optional<IssueKey> issueKey) implements SyncOutcome {
        public ValidationFailed {
            problems = List.copyOf(problems);
            Objects.requireNonNull(issueKey, "issueKey");
            if (problems.isEmpty()) {
                throw new InvalidValueException("Validation failure requires a violation");
            }
        }

        public ValidationFailed(List<Violation> problems) {
            this(problems, Optional.empty());
        }

        @Override
        public int exitCode() {
            return 2;
        }
    }

    record NotFoundOrForbidden(IssueKey key, int status) implements SyncOutcome {
        public NotFoundOrForbidden {
            Objects.requireNonNull(key, "key");
            if (status < 0 || status > 599) {
                throw new InvalidValueException("Invalid HTTP status");
            }
        }

        @Override
        public int exitCode() {
            return 3;
        }
    }

    record AuthenticationFailed(Optional<IssueKey> issueKey) implements SyncOutcome {
        public AuthenticationFailed {
            Objects.requireNonNull(issueKey, "issueKey");
        }

        public AuthenticationFailed() {
            this(Optional.empty());
        }

        @Override
        public int exitCode() {
            return 4;
        }
    }

    record TransportFailed(FailureKind kind, int attempts, Optional<IssueKey> issueKey)
            implements SyncOutcome {
        public TransportFailed {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(issueKey, "issueKey");
            if (attempts < 1) {
                throw new InvalidValueException("Transport attempts must be positive");
            }
        }

        public TransportFailed(FailureKind kind, int attempts) {
            this(kind, attempts, Optional.empty());
        }

        @Override
        public int exitCode() {
            return 5;
        }
    }

    record WriteFailed(RepoPath path, RedactedText why) implements SyncOutcome {
        public WriteFailed {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(why, "why");
        }

        @Override
        public int exitCode() {
            return 6;
        }
    }

    record UnexpectedError() implements SyncOutcome {
        @Override
        public int exitCode() {
            return 70;
        }
    }
}
