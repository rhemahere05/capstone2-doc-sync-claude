package docsync.port;

import docsync.domain.RepoPath;
import docsync.domain.Sha256;

public interface DocumentWritePort {
    void replace(RepoPath path, Sha256 expected, byte[] content);
}
