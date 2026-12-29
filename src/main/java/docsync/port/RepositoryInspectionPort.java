package docsync.port;

import docsync.domain.DocumentSnapshot;
import docsync.domain.RepoPath;
import docsync.domain.RepositorySnapshot;
import java.nio.file.Path;

public interface RepositoryInspectionPort {
    RepositorySnapshot inspect(Path root);

    DocumentSnapshot read(RepoPath path);
}
