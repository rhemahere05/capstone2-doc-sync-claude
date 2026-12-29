package docsync.port;

import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;

public interface JiraReadPort extends AutoCloseable {
    JiraFetchResult fetch(IssueKey key);

    @Override
    void close();
}
