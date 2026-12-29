package docsync.port;

import docsync.domain.DocumentSnapshot;
import docsync.domain.MarkerPair;
import docsync.domain.SyncPlan;
import docsync.domain.issue.JiraIssue;

public interface PlanningPort {
    SyncPlan plan(DocumentSnapshot document, JiraIssue issue, MarkerPair markers);
}
