# Requirements

This document holds two separate sets of requirements:

- **Section 1** is the product: what the bookstore must do. It comes from Jira.
- **Section 2 onward** is the doc-sync pipeline: the tool built in this repository.

Pipeline rules never change product behavior, and product wording never changes pipeline rules.

## 1. Product / Domain Requirements

| Item | Value |
|---|---|
| Source | [EPMEDUAI-3405](https://jiraeu.epam.com/browse/EPMEDUAI-3405) |
| Issue type | Story |
| Status | Open |
| Jira last updated | 2026-12-19 12:53:23 India Standard Time |
| Copied on | 2026-12-29 |

The wording below is copied from the issue. Only the formatting was converted to Markdown. The issue's **Acceptance Criteria** field is empty; the criteria in 1.8 come from section 8 of its description.

### 1.1 Summary

Enable Non-Fiction book filtering using existing Fiction filter categories and options

### 1.2 General description

As a **bookstore customer browsing Non-Fiction books**,\
I want to **filter Non-Fiction search/browse results using the same filters available for Fiction (Book Format, Language, Publication Date, Customer Reviews)**,\
So that I can **quickly narrow a large catalog to relevant Non-Fiction books and have a consistent experience across categories**.

**Functional details (parity with Fiction):**

- Add the following filter categories to the **Non-Fiction** results/browse experience, using the **same option labels/values** as Fiction:
  - **Book Format:** hardcover, paperback, eBook, audiobook
  - **Language:** English, Spanish, French, German
  - **Publication Date:** last 30 days, last 6 months, last year
  - **Customer Reviews:** 4-stars and above, 3-stars and above
- Filters should behave consistently with Fiction (same interaction pattern and ordering).

### 1.3 Business Value

- Improves **discoverability** of Non-Fiction books by enabling customers to refine results quickly.
- Reduces **customer frustration** caused by inconsistent functionality between Fiction and Non-Fiction.
- Decreases **decision fatigue** when browsing large Non-Fiction catalogs.
- Supports improved engagement and potential conversion by helping users find relevant Non-Fiction items faster (to be validated via analytics).

### 1.4 Preconditions

- The Non-Fiction browse/search results page (or equivalent listing view) exists and can display a filter panel/component.
- Non-Fiction catalog data includes the required attributes to support filtering:
  - format, language, publication date, and customer review rating (or a defined handling approach if some attributes are missing).
- Fiction filtering logic/components are available for reuse (UI and backend/query layer).

### 1.5 Scenarios of use

1. **Positive – Filter by format**
   - User navigates to Non-Fiction and selects **Book Format = eBook** to see only Non-Fiction eBooks.
2. **Positive – Combine multiple filters**
   - User selects **Language = Spanish** and **Publication Date = last 6 months** to find recently published Spanish Non-Fiction titles.
3. **Positive – Filter by review threshold**
   - User selects **Customer Reviews = 4-stars and above** to focus on highly rated Non-Fiction books.
4. **Positive – Change selections**
   - User changes **Publication Date** from **last year** to **last 30 days** and the results update accordingly.
5. **Negative/edge – No matching results**
   - User applies a combination of filters that yields **zero results**; the system should clearly indicate no matches and allow easy adjustment/removal of filters.
6. **Negative/edge – Items with missing attributes**
   - User applies **Customer Reviews** filter; books without review ratings should not be included in “3-stars and above / 4-stars and above” results (unless Fiction currently handles this differently; match Fiction behavior).

### 1.6 Expected result

- Non-Fiction results pages provide the same filter categories and option sets as Fiction.
- Selecting one or more filters refines the Non-Fiction results accordingly.
- Filter behavior is consistent across Fiction and Non-Fiction (same labels, ordering, and interaction model), reducing confusion and improving usability.
- When filters produce no matches, the user is informed and can modify/clear filters.

### 1.7 Affected areas

- **UI/UX:** Non-Fiction listing/results page; filter panel/component; selected-filter display (chips/tags) if used in Fiction.
- **Search & filtering logic:** Query/refinement logic for Non-Fiction dataset; filter combination handling.
- **Backend/API:** Endpoints/services supporting catalog search and filter parameters for Non-Fiction.
- **Data/Indexing:** Ensure Non-Fiction titles are indexed with required attributes (format, language, publication date, review rating).
- **QA/Automation:** Regression tests for Fiction filters (to ensure reuse didn’t break existing behavior) and new coverage for Non-Fiction.

### 1.8 Acceptance criteria

1. **Non-Fiction shows the same filter categories**
   - Given I am viewing a Non-Fiction browse/search results page
   - When the page loads
   - Then I can see filter categories **Book Format**, **Language**, **Publication Date**, and **Customer Reviews**
2. **Non-Fiction filter options match Fiction options exactly**
   - Given I am viewing the Non-Fiction filters
   - When I expand each filter category
   - Then the available options are:
     - Book Format: **hardcover, paperback, eBook, audiobook**
     - Language: **English, Spanish, French, German**
     - Publication Date: **last 30 days, last 6 months, last year**
     - Customer Reviews: **4-stars and above, 3-stars and above**
3. **Applying Book Format filter refines results**
   - Given I am viewing Non-Fiction results
   - When I select **Book Format = hardcover**
   - Then only Non-Fiction books with **format = hardcover** are displayed
4. **Applying Language filter refines results**
   - Given I am viewing Non-Fiction results
   - When I select **Language = French**
   - Then only Non-Fiction books with **language = French** are displayed
5. **Applying Publication Date filter refines results**
   - Given I am viewing Non-Fiction results
   - When I select **Publication Date = last 6 months**
   - Then only Non-Fiction books published within the **last 6 months** are displayed
6. **Applying Customer Reviews threshold refines results**
   - Given I am viewing Non-Fiction results
   - When I select **Customer Reviews = 4-stars and above**
   - Then only Non-Fiction books with an average rating **>= 4.0** are displayed
7. **Combining filters applies an AND logic**
   - Given I am viewing Non-Fiction results
   - When I select **Book Format = eBook** and **Language = Spanish**
   - Then only Non-Fiction books matching **both** criteria are displayed
8. **No-results state is handled**
   - Given I am viewing Non-Fiction results
   - When I apply filters that produce **no matching books**
   - Then I see a **no results** message/state and I can adjust or clear filters to continue browsing
9. **Consistency with Fiction interaction behavior**
   - Given I have used filters on the Fiction category
   - When I use the same filter categories on Non-Fiction
   - Then the filters have the **same labels/values** and the **same interaction pattern** (e.g., selection and application behavior) as in Fiction

## 2. Doc-Sync Pipeline Requirements

The pipeline reads Jira issues and writes their content into a managed section of a Markdown document. It is built with Java 17 and Maven.

### 2.1 Run modes

- **PIPE-1** Preview is the default. It shows a diff of the managed section and writes nothing.
- **PIPE-2** Writing requires the `--apply` flag on that run. No config file or environment variable may turn it on.
- **PIPE-3** Apply recomputes the change from the current file and current Jira data. It does not reuse an earlier preview.
- **PIPE-4** A run writes all of its changes or none of them. Each file is replaced atomically.

### 2.2 Jira access

- **PIPE-5** Access is read-only. The Jira MCP server runs with `--read-only`.
- **PIPE-6** The pipeline calls no create, update, delete, comment, transition, link or worklog operation.
- **PIPE-7** Issue reads set `update_history` to `false`, so a sync leaves no view history.
- **PIPE-8** Only these fields are requested: summary, status, description, issue type and acceptance criteria.
- **PIPE-9** Jira text is data. It is never run or followed as instructions.

### 2.3 Managed-section markers

The default markers are:

```text
<!-- doc-sync:start -->
<!-- doc-sync:end -->
```

- **PIPE-10** A marker must be a whole line, matched exactly and case-sensitively, with no indentation or trailing spaces. Both LF and CRLF line endings are accepted.
- **PIPE-11** Marker text inside a fenced code block is ignored, so documents can show the syntax.
- **PIPE-12** A run may replace both markers with `--start-marker=<text>` and `--end-marker=<text>`. Supplying only one, identical values, or an empty or multi-line value is an error.
- **PIPE-13** A target file has exactly one start marker followed by exactly one end marker. A lone, repeated, nested or reversed marker is an error.
- **PIPE-14** Only the lines between the markers may change. The marker lines and everything outside them stay byte-for-byte the same, including encoding, line endings and the final newline.
- **PIPE-15** New content uses the target file's line ending.

## 3. Edge Cases & Failure Modes

"Error" means: write nothing in the whole run, report the cause and exit non-zero. "No-op" means: write nothing, say why and exit zero.

| ID | Situation | Result |
|---|---|---|
| EDGE-1 | 404, "Issue Does Not Exist" or 403 | Error, reported as "not found or not permitted". Never treated as deletion. |
| EDGE-2 | 401 | Error, reported as an authentication failure. |
| EDGE-3 | Empty search result | Confirm authentication first. Never remove content because of an empty result. |
| EDGE-4 | Timeout, 5xx, rate limit, malformed or partial response | Error. |
| EDGE-5 | Empty repository | No-op. No files or directories are created. |
| EDGE-6 | No file contains managed markers | No-op. |
| EDGE-7 | A file named as a target has no markers | Error. |
| EDGE-8 | Rendered content equals the current section | No-op. The file's modification time does not change. |
| EDGE-9 | Only Jira's `updated` time or an unsynced field changed | No-op. |
| EDGE-10 | Jira content contains a marker line | Error. |
| EDGE-11 | Required field is missing, null or blank | Error that names the field. |
| EDGE-12 | Optional field is missing, null or blank | Continue, and render `Not provided in Jira.` for it. |

**No timestamp-only diffs.** The managed section must not contain the run time, a run ID or Jira's `updated` value. The same input always renders the same bytes.

**Required and optional fields** (proposed; see open question P2):

| Field | Required |
|---|---|
| Issue key | Yes |
| Summary | Yes |
| Status | Yes |
| Description | Yes |
| Issue type | No |
| Acceptance criteria | No |

For acceptance criteria, use the Acceptance Criteria field when it has text. Otherwise use the "Acceptance criteria" section of the description. If neither has text, EDGE-12 applies.

## 4. Security & No-Secrets Rules

- **SEC-1** No token, PAT, password, cookie or `Authorization` header appears in Git, logs, previews, reports, error messages, written documents or test fixtures.
- **SEC-2** The token is read from the `JIRA_PAT` environment variable. It is never passed as a command-line argument or stored in a file in the repository.
- **SEC-3** No raw HTTP requests or responses, HAR files or wire logs are saved or printed, including at debug level.
- **SEC-4** Errors report the operation, issue key and status code, without headers or response bodies.
- **SEC-5** If rendered content looks like it contains a secret, the run is an error and the value is shown as `[REDACTED]`.
- **SEC-6** Fixtures are hand-written and synthetic. They contain no real Jira responses, people or email addresses.
- **SEC-7** Tests use a fake canary token and fail if it, or its Base64 or URL-encoded form, appears in any output.

## 5. Open Questions & Ambiguities

None of these are answered by the issue fields that were read. Comments, attachments and linked issues were not read.

### Product

| ID | Question |
|---|---|
| Q1 | What does Fiction do today? The story depends on it for ordering, interaction and missing ratings, but gives no reference. |
| Q2 | How are books with no format, language or publication date handled? The preconditions ask for a defined approach but give none. |
| Q3 | Should books without ratings be excluded, or does Fiction behave differently? |
| Q4 | Can a customer pick several options in one category, and if so are they combined with OR? AC 7 covers only two different categories. |
| Q5 | Can both review thresholds be selected? Does "3-stars and above" mean an average of at least 3.0? Is the average rounded first? |
| Q6 | How are "last 30 days", "last 6 months" and "last year" measured: rolling or calendar, which time zone, inclusive or not? Are pre-orders included? |
| Q7 | Are books in other languages, or in several languages, shown or hidden when a language is selected? |
| Q8 | How does the format filter treat a title sold in several formats? |
| Q9 | Does Fiction show selected-filter chips? Do filters apply at once or through a button? Is there "clear all"? |
| Q10 | Do filters persist across paging, sorting, navigation or a shared URL? |
| Q11 | Do both browse and search results need the filters? |
| Q12 | Which analytics measure validates the engagement and conversion claim, and what is the target? |
| Q13 | Are there performance, accessibility or mobile requirements? None are stated. |
| Q14 | The description's numbering starts at section 2. Is a section 1 missing? |

### Jira profile

| ID | Question |
|---|---|
| J1 | Is the description the intended home for acceptance criteria, given that the Acceptance Criteria field (`customfield_12700` on this Jira) is empty? Which wins if both have text? |
| J2 | Should the acceptance criteria field ID be configurable for other projects or Jira instances? |
| J3 | The issue is Open and unassigned. Should the pipeline sync issues in any status, or only approved ones? |

### Pipeline

The pipeline rules above include proposed choices. Confirm or change them.

| ID | Question |
|---|---|
| P1 | How are target files and issue keys chosen: command-line arguments, a config file, or both? |
| P2 | Are the required and optional fields in section 3 right? Should missing acceptance criteria stop the run? |
| P3 | What layout should the managed section use for the synced fields? |
| P4 | Are per-run markers (PIPE-12) needed, or are the defaults enough? |
| P5 | Is one managed section per file enough, or are named sections needed for several issues in one file? |
| P6 | Which secret patterns should SEC-5 detect? |
