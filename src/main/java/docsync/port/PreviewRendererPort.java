package docsync.port;

import docsync.domain.RedactedText;
import docsync.domain.SyncPlan;

public interface PreviewRendererPort {
    RedactedText render(SyncPlan plan);
}
