package docsync.port;

import docsync.domain.RepositorySnapshot;
import docsync.domain.SyncPlan;
import docsync.domain.SyncRequest;
import docsync.domain.Violation;
import java.util.List;

public interface ValidationPort {
    List<Violation> validateRequest(SyncRequest request, RepositorySnapshot repository);

    List<Violation> validatePlan(SyncPlan plan);
}
