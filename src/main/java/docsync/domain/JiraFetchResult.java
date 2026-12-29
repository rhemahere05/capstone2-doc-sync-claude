package docsync.domain;

import docsync.domain.issue.JiraIssue;
import java.util.Objects;

public sealed interface JiraFetchResult permits JiraFetchResult.Found, JiraFetchResult.NotFound,
        JiraFetchResult.AuthFailed, JiraFetchResult.TransportFailed,
        JiraFetchResult.ConfigurationFailed {

    record Found(JiraIssue issue) implements JiraFetchResult {
        public Found {
            Objects.requireNonNull(issue, "issue");
        }
    }

    record NotFound(int status) implements JiraFetchResult {
        public NotFound {
            if (status < 0 || status > 599) {
                throw new InvalidValueException("Invalid HTTP status");
            }
        }
    }

    record AuthFailed() implements JiraFetchResult {
    }

    record TransportFailed(FailureKind kind, int attempts) implements JiraFetchResult {
        public TransportFailed {
            Objects.requireNonNull(kind, "kind");
            if (attempts < 1) {
                throw new InvalidValueException("Transport attempts must be positive");
            }
        }
    }

    record ConfigurationFailed(Violation.Code code) implements JiraFetchResult {
        public ConfigurationFailed {
            Objects.requireNonNull(code, "code");
        }
    }
}
