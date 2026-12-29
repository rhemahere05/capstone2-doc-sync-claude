# Design Review: doc-sync

Reviewed: [requirements.md](requirements.md) and [architecture.md](architecture.md) at commit `81512c8`, on 2026-12-29.

## Verdict

**Not ready for Gate 5 coding.** The shape of the design holds: preview by default, byte slicing around markers and typed outcomes. Several controls it relies on do not work as written, and four of them were disproved by test or by reading the dependency's source (M1, M2, T1, H1).

| Severity | Count | Meaning |
|---|---|---|
| High | 13 | Can leak a secret, damage human content or defeat a stated control. Close before coding the affected part |
| Medium | 23 | Wrong or unreliable behavior in realistic cases. Close before release |
| Low | 8 | Rough edges. Fix when convenient |

**Basis** column: *Tested* means reproduced with Java 17.0.13 on Windows 11. *Source* means read in `mcp-atlassian` 0.25.2. *Design* means reasoned from the documents and not reproduced.

## 1. Secret exposure and layered encodings

| ID | Sev | Basis | Risk or gap | Mitigation |
|---|---|---|---|---|
| S1 | High | Design | The startup check covers only `jdk.httpclient.HttpClient.log`. `javax.net.debug` can print decrypted TLS traffic, including `Authorization`. `jdk.internal.httpclient.debug` and options injected through `JAVA_TOOL_OPTIONS` or `JDK_JAVA_OPTIONS` are also unchecked | Refuse to start if any of these is set. Run the canary test once with each |
| S2 | High | Design | "Only `ConsoleReporter` prints" does not bind libraries. The MCP Java SDK logs through SLF4J and may log whole messages at debug level. Uncaught exceptions print from the JVM | Bind `slf4j-nop`, set a default uncaught-exception handler, and have canary tests capture the whole process output, not the reporter's |
| S3 | High | Tested, Source | The process that receives the PAT is downloaded at run time. Pinning `mcp-atlassian` does not pin its dependencies. Versions 0.24.11 and 0.25.2 are both already cached on the development machine, and the Claude Code config is unpinned | Install ahead of time from a hash-locked requirements file and launch that install with no download. Pin the Claude Code config too |
| S4 | Medium | Design | Decode limits are ambiguous. Commit hashes and long identifiers also decode, so "depth exceeded is a failure" can block ordinary tickets. Six decoders over three layers of a 1 MiB input can exceed 4 MiB | Decode candidate substrings of a minimum length, keep only valid UTF-8 results, deduplicate, and stop when nothing new appears. Fail only if the third layer still yields new candidates |
| S5 | Medium | Design | A token inside a longer Base64 run, wrapped over lines, unpadded, or split by zero-width characters or markup can be missed | Try all four Base64 offsets, join wrapped runs, accept missing padding, and scan a normalized copy without invisible characters |
| S6 | Medium | Design | Line-by-line redaction of a diff misses private keys and wrapped values. Redacting before diffing can hide a real change when two secrets both become `[REDACTED]` | Scan full texts, diff the originals, then mask every affected line in the output |
| S7 | Medium | Design | The description is copied through, so names, email addresses and `[~user]` mentions reach Git. This contradicts "no user name or email address" | Limit that claim to fields the pipeline adds. Detect emails and mentions, and warn or fail |
| S8 | Medium | Design | Jira text lands in repository files that coding agents later read. PIPE-9 protects only the pipeline. Remote images and raw HTML can also act as trackers | Render Jira text inside a fenced block (see M4) and label the section as external content |
| S9 | Low | Design | A ticket that documents authentication (`Authorization: Bearer <token>`) is blocked permanently | Exempt obvious placeholders from pattern rules. Never exempt a match on the real token |
| S10 | Low | Design | SEC-7 requires canary checks for Base64 and URL encoding only; the architecture also claims Unicode, HTML and hex | Extend SEC-7: one canary test per encoding, plus combined layers |

## 2. Preserving human-owned content

| ID | Sev | Basis | Risk or gap | Mitigation |
|---|---|---|---|---|
| C1 | High | Design | A section is not bound to an issue. A wrong `--issue` replaces one ticket's content with another's | If the section is not empty, require its `## <KEY>:` heading to match. Put the check in requirements |
| C2 | High | Design | An unclosed `<!--` or raw HTML tag in Jira text can hide the end marker and the human text after it when rendered. Re-parsing the markers does not notice | Fence the Jira text (M4), or reject unbalanced HTML |
| C3 | High | Design | A home-made fence detector will differ from Markdown: `~~~`, longer fences, fences in lists or quotes, markers inside HTML comments. A marker shown as an example could become the write target | Use a CommonMark parser for block ranges, or define a strict subset and fail on anything else. Add table tests |
| C4 | High | Tested | `core.autocrlf` is `true` here and there is no `.gitattributes`. LF, mixed and no-final-newline fixtures can be rewritten on checkout, so byte-exact tests depend on the machine | Add `src/test/resources/** -text`, or build the bytes in test code |
| C5 | Medium | Design | A marker with a trailing space, indentation or wrong case, a CR-only file, or an unclosed fence in a scanned file ends as "no marked file" with exit 0 | Fail, or warn loudly, when a line looks like a marker but does not match. Make CR-only an error |
| C6 | Medium | Design | Without `--target`, apply writes to whichever file has markers. The architecture does not say discovery honors the protected paths | Require `--target` with `--apply`. Apply the protected list to discovery |
| C7 | Medium | Design | The section's bytes are not fully defined: blank lines inside the markers, final line ending, empty section, BOM before a marker on line 1, lone CR, U+2028 and control characters in Jira text | Specify each and add golden-file tests |
| C8 | Medium | Design, Source | Moving the acceptance criteria is ambiguous. "Next heading of the same kind" is undefined. In EPMEDUAI-3405 the converted heading is an indented list line, and the move works only because it is last. A filled field plus a description section renders two sets of criteria | Do not split in version 1: keep the description whole and fill the criteria heading from the field, or point to the description. This changes requirements section 3 |
| C9 | Medium | Design | Hand edits inside the section are overwritten. Because apply recomputes (PIPE-3), it can write a change nobody previewed | Print a plan hash in preview and accept `--expect=<hash>` on apply |
| C10 | Low | Design | Editors that trim trailing spaces will produce a diff on every run | Turn trailing-space line breaks into `\` breaks, or fence the text |
| C11 | Low | Design | Custom markers can be ordinary text such as `---`, and `<!-- -->` is awkward to quote in PowerShell | Drop per-run markers from version 1 (see P4) |

**Already sound:** copying the bytes before and after the section keeps the BOM, the human text's line endings and a missing final newline. Keep that design and test each case.

## 3. MCP and REST adapter differences

| ID | Sev | Basis | Risk or gap | Mitigation |
|---|---|---|---|---|
| M1 | High | Tested, Source | **The `.env` control is wrong.** The server calls `load_dotenv(override=True)`, which searches upward from its **install folder** (the `uv` cache under the user profile), not the working directory. A `.env` in any parent folder, including the home folder, would replace the `JIRA_URL` and token the CLI passed, bypassing the origin allowlist. No such file exists there today | Always pass `--env-file` naming an empty file installed with the tool; the server then skips the search. Test with a decoy `.env` |
| M2 | High | Source | The server retries by itself: 3 retries on 429, 502, 503, 504 and connection errors, honoring `Retry-After` up to 60 s, with a 75 s request timeout. Stacked on the CLI's 3 attempts this allows 12 requests and breaks the 30 s cap and 90 s budget | Set `ATLASSIAN_RETRY_TOTAL=0` and `JIRA_TIMEOUT=30` for the child |
| M3 | High | Source | The server reports 403 as "Authentication failed for Jira API (403)". Mapping by wording gives an authentication failure, contradicting EDGE-1 | Map by the status code in the message, only on tool errors. Contract-test 401, 403, 404, 429 and 500 against the pinned server with a stub |
| M4 | High | Design, Source | No markup handling is specified. REST returns Jira wiki markup, so `# item` becomes a heading and `{code}` breaks. The MCP conversion is lossy: EPMEDUAI-3405 came back with `****` bold artifacts, `1. 2.` numbering and lines indented enough to render as code | For version 1, show the description verbatim in a fenced block whose fence is longer than any inside it. This also covers C2, C10 and S8. A converter can come later |
| M5 | Medium | Source | `<version>` is a placeholder. Error wording, `{"value": null}` fields and conversion can change between releases | Pin 0.25.2, the version reviewed here, and rerun contract tests on any upgrade |
| M6 | Medium | Source | The architecture says the MCP cap applies only after the server has read the response. The server has its own cap, `ATLASSIAN_MAX_RESPONSE_BYTES`, default 64 MiB. Whether the Java SDK can limit an incoming message is unverified | Set the server cap to 1 MiB, and spike the SDK limit before promising one |
| M7 | Medium | Source | The server follows redirects and blocks only unsafe (SSRF) targets, so the allowlist is not enforced on the address actually answering | Accept and document it, or require REST |
| M8 | Medium | Design, Source | A moved issue can return under a new key. The server may also call other endpoints (epic and field lookups), so "one tool" is not "one endpoint" | Require the returned key to equal the requested one. Reword the MCP column of the control table |

**Recommendation:** ship one adapter in version 1. Choose REST if the HTTP policy in section 4 of the architecture is mandatory; it avoids M1 to M3 and M5 to M7. That needs a change to PIPE-5 and the Jira access rule in `CLAUDE.md`. Choose MCP only with the mitigations for M1, M2 and M3.

## 4. Path traversal and TOCTOU

| ID | Sev | Basis | Risk or gap | Mitigation |
|---|---|---|---|---|
| T1 | High | Tested | For a Windows junction, `Files.isSymbolicLink` is `false` and `Files.walk` goes into it. Inspection can read, and select as a target, files outside the root | Walk with a visitor, skip entries whose attributes report `isOther`, and require each real path to stay under the real root |
| T2 | Medium | Tested | `REQUIREMENTS.MD`, `requirements.md.` and `REQUIR~1.MD` all open `requirements.md`. A string check against protected paths can be bypassed | Compare only after `toRealPath`, which returned the real name in all three cases, or use `Files.isSameFile` |
| T3 | Medium | Design | Hash check and move are two steps. An editor save or a swapped parent folder can slip in between | Resolve the parent again just before the move and keep the window minimal. Document the remaining risk |
| T4 | Medium | Tested | An atomic move fails with `AccessDeniedException` if the target is held open or is read-only | Report `WriteFailed`, delete the temporary file, retry at most briefly, and never fall back to a non-atomic copy |
| T5 | Medium | Design | A temporary file can change the document's permissions (owner-only on POSIX), survive a crash in the repository, or be moved before its data reaches disk | Copy permissions, flush before the move, use a recognizable name and clean it up |
| T6 | Medium | Design | Replacing a target that is itself a link turns it into a regular file. A hard-linked copy keeps the old content | Reject link and reparse-point targets. Document hard links |

## 5. HTTP retries and timeouts

These apply to the REST adapter. M2 covers MCP.

| ID | Sev | Basis | Risk or gap | Mitigation |
|---|---|---|---|---|
| H1 | High | Tested | JDK 17's request timeout does not cover the body. With a 2 s timeout and a body stalled for 6 s, the call succeeded after 6.3 s. A trickling response can hang the run | Use `sendAsync` with a deadline and cancel on expiry. Test with a stalling stub |
| H2 | Medium | Design | Three 30 s attempts plus backoff is 93 s, over the 90 s budget; with two 30 s `Retry-After` waits it reaches 150 s. Which limit wins is not stated | One monotonic deadline governs. Each attempt gets the smaller of 30 s and the time left |
| H3 | Medium | Design | "Honored up to 30 s" means retrying sooner than the server asked | If `Retry-After` exceeds the cap or the budget, stop. Test date values, negatives and garbage |
| H4 | Medium | Design | `BodyHandlers.ofString` reads everything before any size check | Count bytes in a custom body subscriber and cancel at 1 MiB. Do not request compression |
| H5 | Medium | Design | Jira can signal a failed login in a response header while answering 200, and a 403 can be a CAPTCHA or firewall block. Not verified on this instance | Treat a login-failed header as `AuthenticationFailed` and test it. Word 403 as "not found or not permitted", as now |
| H6 | Low | Design | DNS, TLS, reset and 408 handling is unspecified, as are outcomes for a missing token, a disallowed origin or a server that will not start. The `SyncOutcome` sketch would not compile: no record implements `exitCode()` | Add a row per case and fix the sketch |

**Already sound:** no retry on 401, 403 or 404, no write after any failure, and no truncation of oversized responses.

## 6. Proposed decisions

| Item | Proposal | Review | Before Gate 5? |
|---|---|---|---|
| P1 | Targets and keys from command-line arguments | Accept, with `--target` required for `--apply` (C6) | Close |
| P3 | Section layout | **Do not accept yet.** It depends on markup handling (M4) and acceptance criteria (C8) | Must close |
| P4 | Per-run markers | Defer (C11). Needs a change to PIPE-12 | Can wait if removed |
| P5 | One issue and one section per run | Accept, once the section is bound to its key (C1) | Close |
| P6 | Secret patterns "to be extended" | **Do not accept.** An open-ended list cannot be tested. Write the exact patterns and limits (S4, S5) | Must close before the redactor |
| J2 | `customfield_12700` in a JAR resource | Accept for this Jira: a field search confirmed the ID, though the field is empty on EPMEDUAI-3405. Changing it needs a rebuild | Close |

### Not in the proposal table

| Item | Question | Before Gate 5? |
|---|---|---|
| New D1 | MCP or REST for version 1 (section 3) | **Must close** |
| New D2 | Verbatim fenced description or converted Markdown (M4) | **Must close** |
| New D3 | How a section is bound to its issue (C1) | **Must close** |
| New D4 | Which Markdown rules the marker parser follows (C3) | **Must close** |
| J1 | Where acceptance criteria live and which source wins | **Must close** with the story owner |
| P2 | Required and optional fields | **Must close** |
| J3 | Which issue statuses may be synced | Can stay open; any status is safe with preview |
| Q1 to Q14 | Bookstore product behavior | Can stay open. The pipeline copies text and does not implement filters |

### Smaller gaps

| ID | Sev | Gap | Mitigation |
|---|---|---|---|
| G1 | Low | "Empty repository" (EDGE-5) is not defined: no files, or no Markdown | Define it as no eligible Markdown file |
| G2 | Low | Preview exits 0 with or without changes, so CI cannot detect drift | Consider a `--check` flag with its own exit code |
| G3 | Low | `CLAUDE.md` puts product specs in `specs/`, but they are in `requirements.md` at the root | Add the file to the `CLAUDE.md` layout table |

## Order of work

1. Close D1, D2, D3, D4, J1, P2, P3 and P6.
2. Correct `architecture.md` for M1, T1 and H1, and for M2 and M3 if MCP stays.
3. Add `.gitattributes` (C4) before writing the first byte-level test.
4. Then start Gate 5 with the marker parser and planner, which need neither Jira nor a token.
