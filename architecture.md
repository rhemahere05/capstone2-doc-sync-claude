# Architecture

`doc-sync` is a command-line tool that copies one Jira issue into the managed section of one Markdown document. It is a modular monolith on Java 17 and Maven, built with ports and adapters.

This document covers the pipeline only. Product requirements stay in section 1 of [requirements.md](requirements.md). Rule IDs such as PIPE-2, EDGE-1 and SEC-5 refer to that file.

## 1. System Boundaries & Mode Default

```text
doc-sync --repo <dir> --issue <KEY> [--target <file>] [--apply]
         [--jira-adapter=mcp|rest] [--start-marker=<text> --end-marker=<text>]
```

| Inside the boundary | Outside the boundary |
|---|---|
| Reading documents under `--repo` | Git commit, push and pull requests |
| Reading one Jira issue | Every Jira write |
| Planning, validating and previewing | Editing product specs |
| Replacing one managed section, with `--apply` only | Scheduling and unattended runs |

### Write guarantees

| Path | Writes to the repository | Writes to any remote system |
|---|---|---|
| Preview (default) | None | None |
| No-op | None | None |
| Any failure | None | None |
| `--apply` with a change | One file, replaced atomically | None |

- Preview creates no temporary files, logs, caches or report files. All output goes to stdout and stderr.
- Only `--apply` on the command line enables writing (PIPE-2). The write adapter is not constructed without it.
- The guarantees cover the target repository and remote systems. `uvx` may update its own package cache outside the repository.

### Specs and code stay separate

- Pipeline code lives in `src/`. Product specs live in `requirements.md` and `specs/`.
- The pipeline never writes to `requirements.md`, `architecture.md`, `CLAUDE.md`, `specs/`, `.claude/` or `.git/`, even if asked to with `--target`.
- Code contains no issue keys, product titles or requirement text. Test fixtures use invented ones.

## 2. Ports & Adapters

```text
cli ──> application ──> domain <── adapters
                          ^
                        ports (interfaces)
```

One Maven module, one JAR. Package boundaries replace module boundaries, and ArchUnit tests run by `mvn test` enforce them.

| Package | Contains | May depend on |
|---|---|---|
| `docsync.domain` | Records, marker parser, planner, validator, redactor, preview renderer | JDK only |
| `docsync.port` | Interfaces | `domain` |
| `docsync.application` | `SyncService`: the order of steps | `port`, `domain` |
| `docsync.adapter.*` | File system, MCP, REST, console | `port`, `domain` |
| `docsync.cli` | Argument parsing and wiring | All of the above |

### Interfaces

```java
public interface RepositoryInspectionPort {
    RepositorySnapshot inspect(Path root);            // Markdown files, never writes
    DocumentSnapshot read(RepoPath path);             // raw bytes and SHA-256
}

public interface JiraReadPort extends AutoCloseable {
    JiraFetchResult fetch(IssueKey key);              // Found | NotFound | AuthFailed | TransportFailed
}

public interface PlanningPort {
    SyncPlan plan(DocumentSnapshot document, JiraIssue issue, MarkerPair markers);
}

public interface ValidationPort {
    List<Violation> validateRequest(SyncRequest request, RepositorySnapshot repository);
    List<Violation> validatePlan(SyncPlan plan);
}

public interface RedactionPort {
    List<SecretFinding> scan(String text);
    RedactedText redact(String text);
}

public interface PreviewRendererPort {
    RedactedText render(SyncPlan plan);
}

public interface ReportingPort {
    void report(SyncOutcome outcome);
}

public interface DocumentWritePort {                  // wired only for --apply
    void replace(RepoPath path, Sha256 expected, byte[] content);
}
```

### Implementations

| Port | Implementation | Notes |
|---|---|---|
| `RepositoryInspectionPort` | `FileSystemRepository` | Skips `.git/`, `target/` and links that leave the root |
| `JiraReadPort` | `McpJiraReader` (default) | MCP Java SDK over stdio |
| `JiraReadPort` | `RestJiraReader` | JDK `HttpClient`, `GET` only |
| `PlanningPort` | `ManagedSectionPlanner` | Pure function, no I/O or clock |
| `ValidationPort` | `SyncValidator` | Request, path and plan checks |
| `RedactionPort` | `LayeredRedactor` | Section 4 |
| `PreviewRendererPort` | `UnifiedDiffRenderer` | Diff of the managed section |
| `ReportingPort` | `ConsoleReporter` | The only class that prints |
| `DocumentWritePort` | `AtomicFileWriter` | Temporary file, then atomic move |

`ReportingPort` accepts only outcomes whose text is already `RedactedText`, so unredacted strings cannot reach the console by mistake.

### MCP adapter rules

- Start a pinned version, `mcp-atlassian==<version> --read-only`, with `uvx` resolved to an absolute path.
- Use a working directory outside the target repository, so its `.env` or tool config files cannot be picked up.
- Give the child only the variables it needs. Pass the token as `JIRA_PERSONAL_TOKEN`, taken from `JIRA_PAT`, never as an argument.
- Call one tool, `jira_get_issue`, with the fields of PIPE-8, `comment_limit=0` and `update_history=false`.
- Do not forward the server's stderr.
- Treat a field returned as `{"value": null}` as empty.

The two adapters are **not interchangeable byte for byte**: the MCP server converts Jira markup to Markdown, while REST returns the markup as stored. Changing adapter, or MCP server version, can change the preview with no change in Jira. Use one adapter per document.

### Order of steps

1. Refuse unsafe JVM diagnostic settings and parse command-line arguments.
2. Inspect the repository and select a target. An empty repository, or no marked file, ends here without contacting Jira.
3. Validate the target path and its managed markers.
4. The Jira adapter checks `JIRA_URL` against the origin allowlist and checks that `JIRA_PAT` is set, then fetches the issue.
5. Render the section, scan it for secrets, and build the planned bytes.
6. Validate the plan.
7. Compare. Equal bytes end as a no-op.
8. Preview, or with `--apply`, write.

Without `--target`, the run uses the only file that has markers. No marked file is a no-op (EDGE-6); more than one is a validation failure.

## 3. Managed-Section & Diff Rules

### Markers

```text
<!-- doc-sync:start -->
<!-- doc-sync:end -->
```

- Matching follows PIPE-10 to PIPE-13: whole line, exact, case-sensitive, one pair per file, ignored inside fenced code blocks.
- `--start-marker` and `--end-marker` override both for one run.
- Documents must be valid UTF-8. A leading byte order mark is kept and ignored when matching.
- An unclosed code fence in a target file is a validation failure.

### Preserving human content

The planner works on bytes, not on re-encoded text:

```text
planned = original[0 .. end of start marker line]
        + rendered section
        + original[start of end marker line .. end of file]
```

The first and last parts are copied, so content outside the markers cannot change (PIPE-14).

### Deterministic rendering

```markdown
## <KEY>: <summary>

- **Status:** <status>
- **Issue type:** <issue type>

### Description

<description>

### Acceptance criteria

<acceptance criteria>
```

- The same issue, markers and line ending always give the same bytes.
- The section holds no run time, run ID, `updated` value, user name or email address.
- Jira text is changed only to apply the line ending and remove trailing blank lines. Trailing spaces stay, because Markdown uses them for line breaks.
- Missing optional fields render as `Not provided in Jira.` (EDGE-12).
- When the Acceptance Criteria field is empty, the "Acceptance criteria" section of the description is **moved** under that heading, not copied. A heading matches after removing leading spaces, heading marks, numbering, bold marks and a final colon, ignoring case. The section ends at the next heading of the same kind or at the end of the text. Two matches are a validation failure.

### Plan validation

Before comparing, the planned bytes are parsed again. The same single marker pair must be found, around exactly the rendered section. This rejects Jira text that contains a marker line (EDGE-10) or leaves a code fence open, either of which would break the next run.

### Line endings and final newline

| Case | Behavior |
|---|---|
| File uses LF or CRLF | The section uses the start marker line's ending (PIPE-15) |
| Mixed endings | Same rule, and the report says `MIXED` |
| Only line endings differ | A change, labelled `line endings only` |
| No final newline | Kept as it is |
| CR-only file | Markers are not recognized |

Every preview and apply report states, for the target: line ending (`LF`, `CRLF` or `MIXED`), final newline (`present` or `absent`), and confirmation that bytes outside the markers are unchanged.

### Diff and apply

- The preview is a unified diff of the section, with repository-relative paths and no timestamps.
- Both the old and new lines pass through redaction before they are shown.
- Apply builds a new plan from the current file and issue (PIPE-3). It checks the file's hash again immediately before the atomic move. If the file changed, the run fails.
- Version 1 handles one target per run, so the all-or-nothing rule (PIPE-4) needs only one atomic move.

## 4. Security, Redaction & HTTP Policy

### Redaction

`LayeredRedactor` looks for the known token value and for secret patterns: `Authorization` and `Cookie` headers, `Bearer` and `Basic` credentials, private key blocks and token-like assignments.

It searches the text as it is, and again after decoding Base64 and Base64URL, percent encoding, JSON or Unicode escapes, HTML entities and hex. Decoding repeats on its own results, so combinations such as percent-encoded Base64 are found.

| Limit | Value | When exceeded |
|---|---|---|
| Decoding depth | 3 layers | Failure, not a pass |
| Decoded size per input | 4 MiB | Failure, not a pass |

- A finding in content that would be written is a validation failure (SEC-5). The pipeline never writes a redacted version.
- A finding in a message or preview replaces the whole encoded span with `[REDACTED]`.
- This cannot detect encrypted, compressed or split secrets. It is a safety net, and keeping secrets out of the data remains the main control.

### Endpoint and origin allowlists

Two separate checks must both pass. Both lists are resources inside the JAR, so no argument, environment variable or file in the target repository can widen them.

| Check | Rule |
|---|---|
| Origin | Exact scheme, host and port. HTTPS only. No user info, wildcards or IP literals |
| Endpoint | `GET /rest/api/2/myself` and `GET /rest/api/2/issue/{key}` only |

- `JIRA_URL` is checked against the origin list before the token is read or a process starts.
- Redirects are never followed.
- `{key}` must match `^[A-Z][A-Z0-9_]+-[0-9]+$` before it is used anywhere.
- Tests inject a loopback stub through a constructor. No runtime option does this.

### Path traversal

`--target` must be a relative path. It is rejected if it contains `..` or `:`, or if its real path, after resolving links, is outside the repository root or inside a protected path from section 1. The check runs again before the write. Tests include symbolic links and Windows junctions.

### Failures, retries and limits

| Response | Retry | Result |
|---|---|---|
| 401 | No | `AuthenticationFailed`, stop at once |
| 403, 404 | No | `NotFoundOrForbidden`, stop at once |
| 429 | Yes | `TransportFailed` after the last attempt |
| 500, 502, 503, 504, timeout | Yes | `TransportFailed` after the last attempt |
| Any other error, redirect or unreadable body | No | `TransportFailed` |

| Limit | Value |
|---|---|
| Attempts per request | 3 |
| Backoff | 1 s, then 2 s, with jitter; `Retry-After` honored up to 30 s |
| Connect and request timeouts | 10 s and 30 s |
| Total time for one fetch, retries included | 90 s |
| MCP server start | 120 s, because a first download is slow |
| Response body or MCP message | 1 MiB; larger is a failure, never truncated |

No HTTP or MCP wire logging exists. The tool refuses to start if `jdk.httpclient.HttpClient.log` is set, because that JDK option can print headers.

### What each adapter can enforce

| Control | `rest` | `mcp` |
|---|---|---|
| Origin allowlist | Every request | Only the `JIRA_URL` given to the server |
| Endpoint allowlist | Every request | Replaced by a one-tool allowlist |
| No redirects | Yes | No |
| Status-based failures and retries | Exact | Inferred from error text; unrecognized errors fail without retry |
| Response cap | While reading HTTP | On the MCP message, after the server has read the response |
| Authentication preflight (`/myself`) | Yes | No; a bad token shows up on the issue read |

Version 1 never searches Jira, so the empty-search case (EDGE-3) cannot arise.

If the controls in the `rest` column are mandatory, use `--jira-adapter=rest`. The error-text mapping for `mcp` must be tested against the pinned server version.

## 5. Error & Outcome Model

Expected results are values, not exceptions. Java 17 has no finished pattern matching for `switch`, so each outcome supplies its own exit code.

```java
public sealed interface SyncOutcome {
    int exitCode();

    record Preview(ChangeReport report)                implements SyncOutcome { /* 0 */ }
    record Applied(ChangeReport report)                implements SyncOutcome { /* 0 */ }
    record NoOp(NoOpReason reason)                     implements SyncOutcome { /* 0 */ }
    record ValidationFailed(List<Violation> problems)  implements SyncOutcome { /* 2 */ }
    record NotFoundOrForbidden(IssueKey key, int status) implements SyncOutcome { /* 3 */ }
    record AuthenticationFailed()                      implements SyncOutcome { /* 4 */ }
    record TransportFailed(FailureKind kind, int attempts) implements SyncOutcome { /* 5 */ }
    record WriteFailed(RepoPath path, RedactedText why) implements SyncOutcome { /* 6 */ }
}

public enum NoOpReason { EMPTY_REPOSITORY, NO_MARKED_FILES, UNCHANGED }
```

| Exit | Meaning | Examples |
|---|---|---|
| 0 | Success | Preview, applied, any no-op |
| 2 | Validation failure | Bad arguments or markers, unsafe path, missing required field, secret found |
| 3 | Not found or not permitted | 403, 404, "Issue Does Not Exist" (EDGE-1) |
| 4 | Authentication failure | 401 (EDGE-2) |
| 5 | Transport failure | 429 or 5xx after retries, timeout, oversized or malformed response |
| 6 | Local write failure | File changed since planning, locked file, move failed |
| 70 | Internal error | Unexpected exception, reported without its message or stack trace |

- `status` is 0 when the MCP server reports a missing issue without a code.
- "Not found or not permitted" never means the issue was deleted, and never empties a section.
- Messages carry the operation, issue key and status code only (SEC-4).

### Proof of zero writes

For every outcome except `Applied`, a test records each file's path, hash and modification time before the run and requires the same record after it. An `Applied` test is the positive control. The stubbed Jira records every call and fails the test on anything but a read. See [the guardrail checklist](.claude/skills/jira-mcp-guardrails/SKILL.md).

## 6. Deferred Scope

None of the following has a port, adapter or command-line flag. An unknown flag such as `--publish` is a validation failure.

| Deferred | Needed before it is built |
|---|---|
| Git commit, push and pull request publishing | Approval, a new requirement, a preview of the branch and description |
| Jira create, edit, comment or transition | Approval for the specific write, and a change to PIPE-5 and PIPE-6 |
| Writes to any other remote system | Approval and its own allowlist |
| Scheduled or unattended `--apply` | Approval and a defined reviewer for each change |
| Several issues or targets per run | An answer to P1 and P5, and a recovery plan for partly written files |

Approval alone does not enable a feature: it also needs a requirement change and reviewed code. Architecture tests keep process launching in `McpJiraReader` and HTTP in `RestJiraReader`.

## Proposed decisions

These answer open questions in [requirements.md](requirements.md) provisionally. Confirm them before implementation.

| Question | Proposal |
|---|---|
| P1: how targets and keys are chosen | Command-line arguments only |
| P3: section layout | As shown in section 3 |
| P4: per-run markers | Supported |
| P5: several sections per file | No, one issue and one section per run |
| P6: secret patterns | The list in section 4, to be extended |
| J2: acceptance criteria field ID | A resource in the JAR, `customfield_12700` for this Jira |
