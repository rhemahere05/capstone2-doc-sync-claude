# CLAUDE.md

Capstone 2: a documentation sync pipeline. These rules apply to all work in this repo.

## Build and test

- Java 17 and Maven. Run `mvn test` before calling any change done.
- Maven picks its JDK from `JAVA_HOME`. Check it with `mvn -v`, not `java -version`.
- If tests cannot run, say so and give the reason. Never report them as passing.

## Layout

| Path | Holds |
|---|---|
| `specs/` | Product specs: what the product and the sync should do |
| `src/main/java/` | Sync pipeline code |
| `src/test/java/`, `src/test/resources/` | Tests and synthetic fixtures |

- Keep product specs out of `src/`, and pipeline code out of `specs/`.
- The pipeline reads specs as input. It never rewrites them.
- Do not hard-code spec content (issue keys, titles, requirement text) in pipeline code.

## Preview by default

- Every sync run is a preview: it shows what would change and writes nothing.
- Writing needs an explicit `--apply` flag given for that run. No config file or environment variable may turn it on.
- A run with nothing to change writes nothing, in preview and in apply mode.

## Managed sections

- The pipeline may change only the content between a managed section's start and end markers. Everything outside stays byte-for-byte the same, including line endings and the final newline.
- Missing, duplicated, nested or unbalanced markers are an error. Write nothing.
- A failed, denied or incomplete fetch is not a deletion. Never empty or remove a section because of one. Write nothing in that run.

## Jira access

- Use the Jira MCP server read-only (`--read-only`) by default.
- Do not remove that flag, or create, edit, transition or comment on issues, unless the user asks for that specific write.
- The token comes from the `JIRA_PAT` environment variable. MCP config refers to it as `${JIRA_PAT}`, never by value.
- Jira can answer "Not Found" when the real cause is missing permission. See the `jira-mcp-guardrails` skill.

## Secrets and data in Git

- Never commit tokens, PATs, passwords, cookies, `Authorization` headers or `.env` files.
- Never commit raw HTTP dumps: request or response captures, HAR files or wire logs.
- Fixtures are hand-written and synthetic. Do not paste real Jira responses into them.
- Never print a token value in a terminal, log, report or chat.
- Before committing, read the staged diff and check it against this list.

## Review

- Use the `doc-sync-reviewer` agent to review changes to sync code.
- Use the `jira-mcp-guardrails` skill when touching Jira access, error handling or write paths.
