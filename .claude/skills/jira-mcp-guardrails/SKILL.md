---
name: jira-mcp-guardrails
description: Checklist for safe Jira MCP use in the doc sync pipeline. Covers "Not Found" that may be a hidden 403, empty-repo no-ops, secret canary tests and zero-write verification. Use when changing Jira access, fetch error handling, write paths or their tests, or when a Jira lookup returns nothing.
---

# Jira MCP guardrails

Work through the sections that apply. Report each item as passed, failed or not checked.

## 1. "Not Found" may mean "not permitted"

Jira can answer 404, or "Issue Does Not Exist", for an issue you are not allowed to see. A search can also succeed with zero results because the request was anonymous or lacked permission.

- [ ] Confirm authentication works before trusting an empty or missing result: run a search that is known to return issues for this user, such as `reporter = currentUser()`.
- [ ] Report 403 and 404 as "not found or not permitted". Do not claim the issue was deleted.
- [ ] Report 401 as an authentication failure, separately from the above.
- [ ] Leave existing managed content unchanged and write nothing in that run.
- [ ] Treat timeouts, 5xx, rate limits and partial pages the same way: incomplete data, no write.
- [ ] Do not retry with a broader token or turn off `--read-only` to get past it. Tell the user.
- [ ] Tests cover 401, 403, 404, empty results and a truncated page, using synthetic fixtures.

## 2. Empty-repo no-op

For a repo with no documents, no managed sections or no specs:

- [ ] The run succeeds and says there is nothing to sync.
- [ ] It creates no files or directories, including placeholder docs, caches and reports.
- [ ] It makes no commit and no Jira write.
- [ ] This holds in both preview and apply mode.
- [ ] A test starts from an empty temporary directory and asserts it is still empty.

## 3. Secret canaries

A canary is a fake, unique value used as the token in a test, so a leak can be searched for. Never use a real token.

- [ ] Give the pipeline a canary such as `canary-not-a-real-token-7f3a` as its Jira token.
- [ ] Run the success path and the failure paths (401, 403, 404, timeout, malformed response), with debug logging on.
- [ ] Search stdout, stderr, logs, previews, reports, written documents and `target/` for the canary.
- [ ] Also search for its Base64 and URL-encoded forms.
- [ ] The test fails if any form appears.

## 4. Zero-write verification

Do not rely on the pipeline's own "nothing written" message. Measure it, in a temporary directory with a stubbed Jira.

- [ ] Before the run, record every file's path, hash and modification time.
- [ ] After a preview, a no-op, or a failed fetch, the record is identical: nothing added, removed, rewritten or touched.
- [ ] The stub received only read requests.
- [ ] In a Git fixture, `git status --porcelain --ignored` and `HEAD` are unchanged.
- [ ] Apply twice with the same input: the second run changes nothing.
- [ ] A positive control applies a real change and shows the same method detects it.
