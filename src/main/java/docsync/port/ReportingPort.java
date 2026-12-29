package docsync.port;

import docsync.domain.SyncOutcome;

public interface ReportingPort {
    void report(SyncOutcome outcome);
}
