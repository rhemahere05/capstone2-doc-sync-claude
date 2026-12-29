# Changelog

## Phase P2 — Gated and Deferred Scope

### Summary

Added static and runtime guards that keep publishing, multi-issue/multi-target runs, and unattended apply out of the sync pipeline.

### Changes Made

- Enforced Git-library/process-launch, HTTP GET-only, and single-MCP-tool boundaries.
- Rejected deferred flags, repeated/list-valued scope arguments, wildcards, and directory targets with exit code 2 before service creation.
- Required an interactive-console probe for `--apply`; preview remains unaffected.

### Test Evidence

- `mvn -o clean test`: 204 tests run; 0 failures; 0 errors; 1 skipped; build succeeded.
- The skipped Windows symbolic-link test could not create a symlink in this environment. The directory-junction test passed.
- Jira adapter tests use offline stubs and loopback HTTP; they do not establish live Jira compatibility.

### Known Limitations

- No live Jira request was made; validation covers the offline stub boundary only.
- Interactive and redirected terminal behavior was covered through an injected console probe, not manual PowerShell/Git Bash sessions.
- Console detection prevents accidental unattended apply but can be deliberately spoofed.

### Reviewer Checklist

- [x] Confirm the deferred operations are rejected and no service/Jira read begins for invalid scope.
- [x] Confirm architecture checks enforce only GET requests and `jira_get_issue`.
- [x] Confirm preview remains usable without an interactive console.
- [x] Review the test skip and offline-stub limitations before deployment.
