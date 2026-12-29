# PR Description

## Summary

Implements Phase P2-T01 through P2-T03: enforce deferred-scope boundaries, restrict each run to one issue and one file target, and require an interactive console for `--apply`.

## Changes Made

- Added architecture rules preventing Git-library dependencies and direct Git/process launches, non-GET HTTP request methods, and MCP tool calls outside `McpJiraReader`.
- Added deferred-scope tests for blocked publishing/Git flags and the sole permitted MCP tool, `jira_get_issue`.
- Extended argument parsing to reject repeated or list-valued issue/target options, target wildcards, and directory targets before the sync service can be created.
- Added an injectable console check; unattended `--apply` returns exit code 2 while preview remains available.

## Test Evidence

- `mvn -o clean test` — **BUILD SUCCESS**; 204 tests run, 0 failures, 0 errors, 1 skipped.
- Focused architecture and deferred-scope run — 30 tests passed, 0 failures, 0 errors, 0 skipped.
- The Java 17 Maven enforcer rules passed.
- Jira behavior was exercised with offline stdio/HTTP stubs; no live Jira instance was contacted.

## Known Limitations

- Jira integration evidence is limited to offline stubs and loopback HTTP tests; live Jira behavior was not verified.
- The Windows symbolic-link test was skipped because symbolic-link creation was unavailable in the test environment. The directory-junction test passed in this run.
- Console behavior was tested through the injected probe, not by manually running redirected and interactive sessions in PowerShell and Git Bash. Console detection is an accident-prevention check, not protection against a deliberately faked terminal.

## Reviewer Checklist

- [x] Deferred publish, commit, push, merge, and similar flags fail with exit code 2.
- [x] Invalid issue/target multiplicity, wildcards, and directory targets fail before service creation.
- [x] Architecture rules enforce the Git, HTTP GET-only, and MCP tool boundaries.
- [x] `--apply` requires the attended-console check; preview does not.
- [x] Full offline Maven test suite passes with the skip documented above.
- [ ] Review the remaining live-Jira and manual-console limitations before enabling operational use.
