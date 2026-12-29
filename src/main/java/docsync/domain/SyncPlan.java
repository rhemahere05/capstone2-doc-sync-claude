package docsync.domain;

import java.util.Arrays;
import java.util.Objects;

public record SyncPlan(
        RepoPath path,
        Sha256 expected,
        byte[] content,
        byte[] originalContent,
        byte[] newSection,
        MarkerPair markers,
        IssueKey issueKey,
        String changeLabel) {

    public SyncPlan {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        content = Objects.requireNonNull(content, "content").clone();
        originalContent = Objects.requireNonNull(originalContent, "originalContent").clone();
        newSection = Objects.requireNonNull(newSection, "newSection").clone();
        Objects.requireNonNull(markers, "markers");
        Objects.requireNonNull(issueKey, "issueKey");
        Objects.requireNonNull(changeLabel, "changeLabel");
    }

    @Override
    public byte[] content() {
        return content.clone();
    }

    @Override
    public byte[] originalContent() {
        return originalContent.clone();
    }

    @Override
    public byte[] newSection() {
        return newSection.clone();
    }

    public boolean changed() {
        return !Arrays.equals(originalContent, content);
    }
}
