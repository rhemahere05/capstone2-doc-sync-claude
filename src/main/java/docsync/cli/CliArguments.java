package docsync.cli;

import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.RepoPath;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

public record CliArguments(
        Path repositoryRoot,
        IssueKey issueKey,
        Optional<RepoPath> target,
        boolean apply,
        JiraAdapter jiraAdapter,
        MarkerPair markers) {

    public CliArguments {
        Objects.requireNonNull(repositoryRoot, "repositoryRoot");
        Objects.requireNonNull(issueKey, "issueKey");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(jiraAdapter, "jiraAdapter");
        Objects.requireNonNull(markers, "markers");
        if (apply && target.isEmpty()) {
            throw new IllegalArgumentException("--apply requires --target");
        }
    }

    public enum JiraAdapter {
        MCP,
        REST
    }
}
