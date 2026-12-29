package docsync.testsupport;

import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.port.JiraReadPort;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class FakeJiraReader implements JiraReadPort {

    private final JiraFetchResult result;
    private final List<IssueKey> requestedKeys = new ArrayList<>();
    private boolean closed;

    public FakeJiraReader(JiraFetchResult result) {
        this.result = Objects.requireNonNull(result, "result");
    }

    @Override
    public JiraFetchResult fetch(IssueKey key) {
        requestedKeys.add(Objects.requireNonNull(key, "key"));
        return result;
    }

    @Override
    public void close() {
        closed = true;
    }

    public int callCount() {
        return requestedKeys.size();
    }

    public List<IssueKey> requestedKeys() {
        return List.copyOf(requestedKeys);
    }

    public boolean isClosed() {
        return closed;
    }
}
