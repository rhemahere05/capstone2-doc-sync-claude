# Implementation Plan: doc-sync

Sources: [requirements.md](requirements.md), [architecture.md](architecture.md), [design-review.md](design-review.md) and [CLAUDE.md](CLAUDE.md), at commit `573af67`. Nothing is built yet: there is no `pom.xml` and no code.

## How to use this plan

- Work in the order listed. A task starts only when the tasks it depends on are done.
- Task IDs are `P0-T01`, `P1-T01` and so on. A plain `P1` or `P3` is a question in requirements section 5.
- **Covers** names the design-review finding a task closes.
- **Blocked by** names a sign-off item. See the [checklist](#pre-gate-5-sign-off-checklist).
- Where the review showed the architecture to be wrong, this plan follows the review.
- Java paths are under `src/main/java/docsync/` and test paths under `src/test/java/docsync/`, unless written in full.

### Done means

1. The task's tests are written and `mvn -o test` passes, with skipped tests listed and explained.
2. Tests use only synthetic fixtures, temporary directories and loopback or in-process stubs. No test needs a token, `uvx` or a real Jira.
3. The `doc-sync-reviewer` agent has reviewed the change.

`mvn -o test` works only after one online `mvn test` has filled the local Maven repository. Repeat that after changing dependencies.

## Dependency order

```text
P0-T01 ─> T02 ─> T03 ─> T04 ─┬─> T05 ─> T06
                             ├─> T07
                             ├─> T08
                             └─> T09 (needs P6)

P0 done ─> P1-T01 ─> T02
                 └─> T03 ─> T04 ─> T05 ─> T06 ─> T07 ─> T08 (preview works, no network)
                                                          ├─> T09 ─> T10   (REST)
                                                          ├─> T11          (MCP)
                                                          └─> T12          (apply)
                                            T10, T11, T12 ─> T13 (end to end)
P1 done ─> P2-T01 ─> T02 ─> T03
```

## Phase P0: Safety, Boundaries & Preview Default

Phase P0 adds no file writes and no network client.

### P0-T01: Build scaffold

- **Depends on:** nothing
- **Files:** `pom.xml`, `.gitattributes`, `src/test/java/docsync/BuildTest.java`, `src/test/resources/fixtures/`
- **Work:** Java 17 release target, enforced. Pin exact versions of JUnit 5, ArchUnit, a JSON parser, the MCP Java SDK and `slf4j-nop`. Mark `src/test/resources/** -text`. Remove `JIRA_PAT` from the test JVM's environment.
- **Fails / no-op:** The build fails on a JDK other than 17.
- **Verify:** `mvn -v` reports Java 17. A test reads CRLF, LF and no-final-newline fixtures and asserts their exact bytes. A test asserts `JIRA_PAT` is absent.
- **Covers:** C4

### P0-T02: Package boundaries

- **Depends on:** P0-T01
- **Files:** `package-info.java` in `domain`, `port`, `application`, `adapter` and `cli`; `ArchitectureTest.java`
- **Work:** ArchUnit rules:
  - `domain` uses the JDK only, and `port` uses `domain` only.
  - Adapters do not depend on each other.
  - Only `ConsoleReporter` uses `System.out` or `System.err`.
  - Only `adapter.jira.rest` uses `java.net.http`; only `adapter.jira.mcp` starts processes.
  - Only `AtomicFileWriter` calls file-writing APIs.
- **Fails / no-op:** A violation fails `mvn test`. Rules for packages that are still empty are allowed to match nothing.
- **Verify:** For each rule, a temporary violating class makes the test fail; note this in the pull request.

### P0-T03: Core types and ports

- **Depends on:** P0-T02
- **Files:** `domain/SyncOutcome.java`, `NoOpReason.java`, `IssueKey.java`, `RepoPath.java`, `Sha256.java`, `MarkerPair.java`, `RedactedText.java`, `Violation.java`; the interfaces from architecture section 2 in `port/`
- **Work:** Each `SyncOutcome` record implements `exitCode()`: 0, 2, 3, 4, 5, 6 or 70. `RedactedText` can be created only by the redactor.
- **Fails / no-op:** An invalid issue key or path cannot be constructed. All three `NoOp` reasons exit 0.
- **Verify:** Table tests for exit codes and for valid and invalid keys.
- **Covers:** H6 (the sketch that would not compile)

### P0-T04: Zero-write test harness

- **Depends on:** P0-T03
- **Files:** `src/test/java/docsync/testsupport/TreeSnapshot.java`, `TreeSnapshotTest.java`
- **Work:** Record every entry's path, hash and modification time, without following links, and compare two records.
- **Fails / no-op:** Any added, removed, rewritten or touched entry is reported.
- **Verify:** Positive controls for each of the four changes, plus an unchanged tree.

### P0-T05: CLI parsing with preview as the default

- **Depends on:** P0-T04
- **Files:** `cli/Main.java`, `cli/ArgumentParser.java`, `cli/CliArguments.java`
- **Work:** `--repo`, `--issue`, `--target`, `--apply`, `--jira-adapter`, `--start-marker`, `--end-marker`. Until P1-T08, a valid run stops after its checks.
- **Fails / no-op:** Exit 2 for an unknown, repeated or abbreviated flag, a missing value, only one marker flag, or `--apply` without `--target`. No environment variable or file turns apply on.
- **Verify:** Table tests. `--publish` is rejected. Setting plausible variables such as `DOC_SYNC_APPLY=true` still gives preview.
- **Covers:** C6
- **Blocked by:** P1, P4

### P0-T06: Startup refusal and quiet libraries

- **Depends on:** P0-T05
- **Files:** `cli/StartupGuard.java`, `cli/Main.java`
- **Work:** Refuse to start if `jdk.httpclient.HttpClient.log`, `jdk.internal.httpclient.debug` or `javax.net.debug` is set, directly or through `JAVA_TOOL_OPTIONS` or `JDK_JAVA_OPTIONS`. Bind `slf4j-nop`. Set an uncaught-exception handler.
- **Fails / no-op:** A refusal exits 2, names the setting and never its value. An unexpected exception exits 70 with no message or stack trace.
- **Verify:** One test per property and variable, with injected maps. A subprocess test throws an exception carrying a canary and finds it in no output.
- **Covers:** S1, S2

### P0-T07: Origin and endpoint allowlists

- **Depends on:** P0-T04
- **Files:** `domain/security/OriginPolicy.java`, `EndpointPolicy.java`, `src/main/resources/allowed-origins.txt`
- **Work:** Exact scheme, host and port; HTTPS only. `GET /rest/api/2/myself` and `GET /rest/api/2/issue/{key}` with a fixed set of query parameters. Tests add a loopback origin through a constructor.
- **Fails / no-op:** Exit 2 before the token is read, for another origin, `http`, user info, an IP literal, or no `JIRA_URL`.
- **Verify:** Table tests including look-alike hosts, a trailing dot, upper case, other ports and encoded path segments. A test shows no argument or variable widens the list.

### P0-T08: Path-traversal guards

- **Depends on:** P0-T04
- **Files:** `domain/security/PathPolicy.java` (text rules), `adapter/fs/RealPathGuard.java` (file system)
- **Work:** Reject absolute paths, `..` and `:`. Resolve with `toRealPath`, then require the result to be under the real root and outside `requirements.md`, `architecture.md`, `CLAUDE.md`, `specs/`, `.claude/` and `.git/`. Reject links and junctions (entries reporting `isOther`) as targets.
- **Fails / no-op:** Exit 2. Nothing is opened for writing.
- **Verify:** Upper case, trailing dot and short-name aliases of protected files; a junction leaving the root; a symbolic link, skipped visibly if Windows denies creating one.
- **Covers:** T1 (with P1-T02), T2, T6

### P0-T09: LayeredRedactor

- **Depends on:** P0-T04
- **Files:** `domain/redact/LayeredRedactor.java`, `Decoders.java`, `SecretPatterns.java`
- **Work:** Scan the known token and the agreed patterns, as text and after Base64, Base64URL, percent, JSON or Unicode escape, HTML entity and hex decoding.
  - At most 3 layers, and 4 MiB of decoded text per input.
  - Keep only valid UTF-8 results, deduplicate, and stop when nothing new appears.
  - Try all four Base64 offsets, join wrapped runs and accept missing padding.
  - Scan a normalized copy with invisible characters removed.
- **Fails / no-op:** The limit is exceeded if a third layer still yields new candidates or decoded text passes 4 MiB. That is `ValidationFailed`, never a clean result.
- **Verify:** A canary in each encoding and in combined layers; multi-line private key; both limits. A synthetic 1 MiB ticket full of commit hashes passes. Documentation placeholders are allowed; the real token never is.
- **Covers:** S4, S5, S9, S10
- **Blocked by:** P6

**P0 exit:** `mvn -o test` passes, and every P0 run leaves a test tree unchanged.

## Phase P1: Read Adapters, Planning & Atomic Apply

### P1-T01: Marker parser

- **Depends on:** P0
- **Files:** `domain/markers/MarkerParser.java`, `FenceScanner.java`, `DocumentLayout.java`
- **Work:** PIPE-10 to PIPE-13 on bytes, with custom pairs. Recognize backtick and tilde fences indented up to three spaces. Report BOM, `LF`, `CRLF` or `MIXED`, and final newline.
- **Fails / no-op:** A file with neither marker is not a target. These are failures: a lone, repeated or reversed marker; a near-miss (indent, trailing space, case); CR-only endings; invalid UTF-8; an unclosed fence; a marker inside a list, quote or HTML comment.
- **Verify:** Fixtures for each case, including a marker on line 1 after a BOM and an end marker with no final newline.
- **Covers:** C3, C5
- **Blocked by:** D4

### P1-T02: RepositoryInspectionPort

- **Depends on:** P1-T01
- **Files:** `adapter/fs/FileSystemRepository.java`, `domain/RepositorySnapshot.java`, `DocumentSnapshot.java`
- **Work:** Walk with a file visitor. Skip `.git/`, `target/`, protected paths, links and junctions. Read eligible `.md` files as bytes with SHA-256. Without `--target`, pick the only marked file.
- **Fails / no-op:** No eligible Markdown is `NoOp(EMPTY_REPOSITORY)`; no marked file is `NoOp(NO_MARKED_FILES)`; neither contacts Jira. Two marked files, or an unmarked `--target`, exit 2.
- **Verify:** Empty directory stays empty; a junction to an outside marked file is never read.
- **Covers:** T1, C6, G1
- **Blocked by:** P1

### P1-T03: Issue model, rendering and acceptance-criteria move

- **Depends on:** P1-T01
- **Files:** `domain/issue/JiraIssue.java`, `domain/render/SectionRenderer.java`, `AcceptanceCriteriaSplitter.java`
- **Work:** Render the layout of architecture section 3, with Jira text inside a fence longer than any fence it contains. Define and test every blank line and line ending.
  - Field has text: use it, and leave the description whole.
  - Field empty: **move** the description's "Acceptance criteria" section under that heading. It starts at a matching line and ends at the next line with the same prefix style and indentation, or at the end.
  - Summary is one line, with `<` escaped.
- **Fails / no-op:** Missing required field exits 2 and names it. Missing optional field renders `Not provided in Jira.` Two matching headings, or a marker line anywhere in Jira text, exit 2. An `updated`-only change renders identical bytes.
- **Verify:** Golden files. Synthetic text shaped like converted Markdown (an indented numbered heading) and like wiki markup (`h2.`). Jira text holding `<!--` or fences cannot swallow the end marker.
- **Covers:** C2, C7, C8, M4
- **Blocked by:** D2, J1, P2, P3

### P1-T04: ManagedSectionPlanner

- **Depends on:** P1-T03
- **Files:** `domain/plan/ManagedSectionPlanner.java`, `SyncPlan.java`
- **Work:** `prefix bytes + section + suffix bytes`, using the start marker line's ending. Keep BOM and final newline. A non-empty section must already begin `## <KEY>:` for the requested key.
- **Fails / no-op:** Equal bytes are `NoOp(UNCHANGED)`. A different key exits 2. An ending-only difference is a change labelled `line endings only`.
- **Verify:** For LF, CRLF, MIXED, BOM and no final newline: bytes outside the section are identical, and planning the result again is a no-op.
- **Covers:** C1
- **Blocked by:** D3, P5

### P1-T05: SyncValidator

- **Depends on:** P1-T04, P0-T08, P0-T09
- **Files:** `domain/validate/SyncValidator.java`
- **Work:** Validate the request, then re-parse the planned bytes: the same single pair around exactly the rendered section. Scan the section for secrets.
- **Fails / no-op:** Any violation is `ValidationFailed`. A secret in content to be written stops the run; the content is never redacted and written.
- **Verify:** One test per violation type; a canary in the description reaches no output.

### P1-T06: UnifiedDiffRenderer

- **Depends on:** P1-T05
- **Files:** `domain/preview/UnifiedDiffRenderer.java`
- **Work:** Diff the old and new section only, with relative paths and no timestamps. Scan full texts, diff the originals, then mask every affected line.
- **Fails / no-op:** No change gives no diff. A section too large to diff exits 2.
- **Verify:** Golden diffs. Two different secrets still show a changed line, and neither value appears. A multi-line secret is fully masked.
- **Covers:** S6

### P1-T07: ConsoleReporter

- **Depends on:** P1-T06
- **Files:** `adapter/console/ConsoleReporter.java`, `domain/ChangeReport.java`
- **Work:** Accept only `RedactedText`. State line ending, final newline and that outside bytes are unchanged, computed by comparing them.
- **Fails / no-op:** Each outcome prints one clear reason. Failures show operation, issue key and status only.
- **Verify:** Golden output per outcome; a canary in every free-text input never appears.

### P1-T08: SyncService and end-to-end preview with a fake reader

- **Depends on:** P1-T02, P1-T07, P0-T06, P0-T07
- **Files:** `application/SyncService.java`, `cli/Main.java`, `src/test/java/docsync/testsupport/FakeJiraReader.java`
- **Work:** The step order of architecture section 2.
- **Fails / no-op:** Every path except apply leaves the tree unchanged. No-op before fetch means zero reader calls.
- **Verify:** Each outcome, checked with `TreeSnapshot`.

### P1-T09: Retry policy, deadlines and capped bodies

- **Depends on:** P1-T08
- **Files:** `adapter/jira/rest/RetryPolicy.java`, `Deadline.java`, `CappedBodySubscriber.java`
- **Work:** 3 attempts for 429, 500, 502, 503, 504, timeouts and connection resets. One 90 s monotonic deadline covering headers **and body**, using `sendAsync` with cancellation. 1 MiB body cap. No compression.
- **Fails / no-op:** 401, 403 and 404 are never retried. A `Retry-After` above 30 s or beyond the deadline stops at once. Exhaustion is `TransportFailed`; nothing is truncated.
- **Verify:** Injected clock and sleeper; loopback stub with a stalled body, a trickle, an oversized body, and numeric, date and garbage `Retry-After`.
- **Covers:** H1, H2, H3, H4

### P1-T10: RestJiraReader

- **Depends on:** P1-T09
- **Files:** `adapter/jira/rest/RestJiraReader.java`, `RestIssueMapper.java`
- **Work:** `GET` only, `/myself` first, then the issue with the PIPE-8 fields and `customfield_12700`. Never follow redirects.
- **Fails / no-op:** 401 or a login-failed header exits 4; 403 and 404 exit 3 as "not found or not permitted"; other errors, redirects, bad JSON or a different returned key exit 5. No write in any case.
- **Verify:** Loopback `HttpServer` records every request and fails the test on any non-`GET` or unlisted path.
- **Covers:** H5, H6, M8
- **Blocked by:** D1, J2

### P1-T11: McpJiraReader

- **Depends on:** P1-T08
- **Files:** `adapter/jira/mcp/McpJiraReader.java`, `McpLaunchSpec.java`, `McpErrorClassifier.java`, `McpIssueMapper.java`, `src/main/dist/empty.env`, `tools/mcp-requirements.lock`, `McpContractTest.java`
- **Work:** Run a pre-installed, hash-locked `mcp-atlassian==0.25.2` with `--read-only --env-file <empty.env>`.
  - Working directory: a fixed folder installed with the tool, outside the target repository. This alone does not stop `.env` loading; `--env-file` does.
  - Token only in `JIRA_PERSONAL_TOKEN` in the child environment, never in arguments or files.
  - Set `ATLASSIAN_RETRY_TOTAL=0`, `JIRA_TIMEOUT=30`, `ATLASSIAN_MAX_RESPONSE_BYTES=1048576`.
  - Call only `jira_get_issue`, with `comment_limit=0` and `update_history=false`. Discard stderr.
- **Fails / no-op:** A missing or non-empty `empty.env`, or a wrong server version, exits 2. Start failure or a 120 s start timeout exits 5. Map by status code on tool errors: 401 to exit 4, 403 and 404 to exit 3, anything unrecognized to exit 5.
- **Verify:** An in-repo stdio stub checks arguments, the exact set of child environment names, the one tool call, `{"value": null}`, and each error text. A decoy `.env` changes nothing.
- **Contract test:** `McpContractTest` runs the real server against a loopback stub under an opt-in Maven profile, outside offline `mvn test`. Whether the server accepts a loopback URL, and whether the Java SDK can cap a message, are unverified; spike both first.
- **Covers:** S3, M1, M2, M3, M5, M6
- **Blocked by:** D1, J2

### P1-T12: AtomicFileWriter and `--apply`

- **Depends on:** P1-T08
- **Files:** `adapter/fs/AtomicFileWriter.java`, `cli/Main.java`
- **Work:** Construct only for `--apply`. Write a recognizably named temporary file beside the target, copy permissions and flush. Immediately before the move, re-check the real path and the target's hash. Move with `ATOMIC_MOVE`.
- **Fails / no-op:** A changed hash or path, a read-only or locked target, or an unsupported atomic move is `WriteFailed` (exit 6). Delete the temporary file; never fall back to a copy. No change means no temporary file and an unchanged modification time.
- **Verify:** Success as the positive control; a concurrent edit injected before the move; read-only and held-open targets; a second apply is a no-op; preview never constructs the writer.
- **Covers:** T3, T4, T5

### P1-T13: End-to-end canary and zero-write suite

- **Depends on:** P1-T10, P1-T11, P1-T12
- **Files:** `EndToEndTest.java`
- **Work:** Run every outcome through both adapters with stubs.
- **Fails / no-op:** Not applicable: this is verification.
- **Verify:** The four sections of the [guardrail checklist](.claude/skills/jira-mcp-guardrails/SKILL.md): canary and its Base64 and URL forms absent from all output and `target/`, trees unchanged except on apply, and only read calls made.

**P1 exit:** all High findings have a named passing test.

## Phase P2: Gated / Deferred Scope

These tasks keep features **off**. None of them builds a deferred feature.

### P2-T01: No Git, publishing or Jira writes

- **Depends on:** P1
- **Files:** `ArchitectureTest.java`, `DeferredScopeTest.java`
- **Work:** Assert there is no Git library or `git` launch, no HTTP method other than `GET`, and no MCP tool name other than `jira_get_issue`.
- **Fails / no-op:** `--publish`, `--commit`, `--push` and similar exit 2.
- **Verify:** Flag table test and the ArchUnit rules.
- **Unlocked by:** approval, a new requirement and, for Jira writes, changes to PIPE-5 and PIPE-6.

### P2-T02: One issue and one target per run

- **Depends on:** P2-T01
- **Files:** `cli/ArgumentParser.java`, `DeferredScopeTest.java`
- **Work:** Reject repeated or list-valued `--issue` and `--target`, and directories or wildcards as targets.
- **Fails / no-op:** Exit 2 before any read of Jira.
- **Verify:** Table tests.
- **Unlocked by:** new answers to P1 and P5 and a recovery plan for partial multi-file writes.

### P2-T03: Block unattended apply

- **Depends on:** P2-T02
- **Files:** `cli/AttendedCheck.java`, `DeferredScopeTest.java`
- **Work:** Require an interactive console for `--apply`. The tool has no scheduler. This rule is not yet in the requirements.
- **Fails / no-op:** `--apply` with redirected input or output exits 2. Preview is unaffected.
- **Verify:** Injected console probe, both states. Check by hand in PowerShell and Git Bash; some Git Bash terminals report no console.
- **Limit:** this stops accidents, not someone who fakes a terminal.
- **Unlocked by:** approval and a named reviewer for each scheduled change.

## Pre-Gate-5 sign-off checklist

Coding of a task starts only when its **Blocked by** items are signed. P0-T01 to T04, T07 and T08 are not blocked.

### Proposed decisions

| Sign | Item | Proposal to approve | Review advice | Tasks | Owner / date |
|---|---|---|---|---|---|
| [ ] | P1 | Targets and keys from command-line arguments | Require `--target` with `--apply` | P0-T05, P1-T02 | |
| [ ] | P3 | Layout of architecture section 3, with Jira text fenced | Settle after D2 and J1 | P1-T03 | |
| [ ] | P4 | Per-run markers supported (PIPE-12) | Defer; needs a requirement change | P0-T05, P1-T01 | |
| [ ] | P5 | One issue and one section per run | Accept, with D3 | P1-T04, P2-T02 | |
| [ ] | P6 | Patterns: the token, `Authorization`, `Cookie`, `Bearer`, `Basic`, private keys, token-like assignments | Write exact expressions before signing | P0-T09 | |
| [ ] | J2 | `customfield_12700`, stored as a JAR resource | Accept for this Jira; ID confirmed by field search | P1-T10, P1-T11 | |

### Also blocking, from the design review

| Sign | Item | Working assumption in this plan | Tasks | Owner / date |
|---|---|---|---|---|
| [ ] | D1: adapter | Build both; MCP stays the default. The review advises shipping REST alone if the HTTP policy is mandatory | P1-T10, P1-T11 | |
| [ ] | D2: description format | Verbatim, inside a fence | P1-T03 | |
| [ ] | D3: section binding | `## <KEY>:` must match | P1-T04 | |
| [ ] | D4: marker parsing | Strict subset that fails on anything ambiguous | P1-T01 | |
| [ ] | J1: acceptance criteria | Field wins; otherwise move the description section. The review advises against moving | P1-T03 | |
| [ ] | P2: required fields | As in requirements section 3 | P1-T03 | |
| [ ] | Unattended apply | `--apply` needs an interactive console | P2-T03 | |

J3 (which statuses may be synced) and Q1 to Q14 (bookstore behavior) do not block the pipeline.

### After sign-off

Update `requirements.md` and `architecture.md` to match the signed answers before starting the affected task. At minimum, the architecture needs the corrections for M1, M2, M3, T1 and H1.
