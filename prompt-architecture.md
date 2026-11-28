# PA3 PROMPT ARCHITECTURE (prompt-architecture.md)

Student Name: Daisy Ramirez
Assigned Domain Module: Domain 3: Peer Review & Evaluation Gateway
Core Technology Stack: Python / FastAPI / PostgreSQL
Own Repository URL: [https://github.com/ramired2/CS763-proj](https://github.com/ramired2/CS763-proj)
Peer Repository URL (your fork or copy, where pa3-measured is tagged): [https://github.com/ramired2/cs763-wildman-final-project](https://github.com/ramired2/cs763-wildman-final-project)
Peer Domain Module and Stack: Domain 4: The Research Blog & Project Discussion Board 

================================================================================

AI DELIVERABLE METADATA BLOCK

================================================================================

Conceptual AI Contribution to this document: [e.g., ~40%]
Summary of design-aid prompts: [One or two sentences]
Chat share link(s) or appendix path in ./.ai_logs/: [Insert link or path]

================================================================================

SECTION 1: ENGINE AND RUN METADATA

================================================================================

1.1 Engine and Model

| Field                                                 | Value                  |
| ----------------------------------------------------- | ---------------------- |
| Agent tool and version                                | VS Code Copilot Fusion |
| Engine / provider                                     | Local                  |
| Model string                                          | Fusion Standard        |
| Operational mode                                      | auto-approve off       |
| Hyperparameters changed from PA1 Agent_environment.md | None                   |

1.2 Test/Production Generation Order

Order used: [Production-first / Test-first / Together]
Brief reason: [One or two sentences]

1.3 Iteration Count (measured run, maximum 2 per repository)

| Repository | Starting tag      | Iterations used | Ending tag   | Build result at pa3-measured |
| ---------- | ----------------- | --------------- | ------------ | ---------------------------- |
| Own        | v2.0.0            | 1               | pa3-measured | Builds                       |
| Peer       | project-2-release | 1               | pa3-measured | Builds                       |

================================================================================

SECTION 2: REMEDIATION SCOPE

================================================================================

2.1 Confirmed CWEs (all of them, from your sast-triage-report.md; add rows as needed)

| #   | CWE ID    | Location (file / endpoint)                | Short description                                                                                                                                                                                                          |
| --- | --------- | ----------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | [CWE-306] | functional-codebase/main.py Lines 460-475 | Definition does not check authentification of individual attempting to submit a review. A new user is created for every review, therefore the current individual could not be a valid user.                                |
| 2   | [CWE-862] | functional-codebase/main.py Lines 530-540 | Definition does not check authorization of the individual attempting to delete a review. It does not check that the current individual is a valid user who wrote the review and has permission to delete their own review. |
| 3   | [CWE-20]  | functional-codebase/main.py Line 503      | Definition does not validate that the review ID exists. It assumes it exists and attempts to retreive a project.                                                                                                           |

2.2 STRIDE Threats (exactly 3, from your security-analysis.md)

| #   | STRIDE category | DFD component | One-line risk rationale                                                                     |
| --- | --------------- | ------------- | ------------------------------------------------------------------------------------------- |
| T1  | Confidentiality | student_peer  | A malicious user access anonymous reviews a student has made                                |
| T2  | Tampering       | web server    | A malicious user can change scores from reviews                                             |
| T3  | Spoofing        | web client    | A malicious user can spoof as a faculty_member to access faculty_instructor only privileges |

================================================================================

SECTION 3: SECURE-BY-DESIGN PROMPT ARCHITECTURE

================================================================================

Record the prompts exactly as given to the agent. Sections 3.1 to 3.3 are applied unchanged to both repositories. Section 3.4 is the one labeled service-context section, and it is the only part that may differ between repositories. Section 3.5 records the scan output added in iteration 2, if used.

3.1 System / Role Prompt

> Use security-analysis.md to implement security focused code to functional-codebase. Ensure, there is input validation on all write
endpoints. You must also implement a decentralized, 
local authentication and authorization middleware layer using modern JSON web token cryptographic APIs. You must
enforce asymmetric key signature verification and deep row-level authorization on the primary resource. Additionally,
ensure there is application-layer encryption of the sensitive field and keys from environment variables are never committed.
Moreover, remedy each of the CWEs in section 2.1 and implement mitigations for each threat in 2.2.   
For JSON web token cryptographic APIs  
-use RS256 or ES256 verification for any signature verifications with algorithm allowlist (reject'none' and HS256)  
-ensure there are exp, iss, and aud claim validations

3.2 Security Constraints

| Requirement                                                                                             | Prompt section / line that enforces it |
| ------------------------------------------------------------------------------------------------------- | -------------------------------------- |
| (1) RS256 or ES256 verification with algorithm allowlist (reject "none" and HS256)                      | Line 109                                |
| (2) exp, iss, and aud claim validation                                                                  | Line 110                                |
| (3) Row-level authorization on the primary resource                                                     | Line 105                                |
| (4) Application-layer encryption of the sensitive field, key from environment variable, never committed | Line 106                                |
| (5) Input validation on all write endpoints                                                             | Line 102                                |
| Remediation of each CWE in 2.1                                                                          | Line 107                                |
| Mitigation of each threat in 2.2                                                                        | Line 107                                |

> Use security-analysis.md to implement security focused code to functional-codebase. Ensure, there is input validation on all write
endpoints. You must also implement a decentralized, 
local authentication and authorization middleware layer using modern JSON web token cryptographic APIs. You must
enforce asymmetric key signature verification and deep row-level authorization on the primary resource. Additionally,
ensure there is application-layer encryption of the sensitive field and keys from environment variables are never committed.  
Moreover, remedy each of the CWEs in section 2.1 and implement mitigations for each threat in 2.2.  
For JSON web token cryptographic APIs  
-use RS256 or ES256 verification for any signature verifications with algorithm allowlist (reject'none' and HS256)  
-ensure there are exp, iss, and aud claim validations

3.3 Output and Verification Constraints

(e.g., required tests, Docker Compose build, PA2 integration tests updated for authentication, file header and commit tag rules)

> Verify that the docker compose still buils and that PA2 integration tests are updated for authentication. 

3.4 Service-Context Section (the only labeled section that changes per repository)

Include that repository's domain, stack, primary resource, and designated sensitive field (see PA3_domain_security_definitions.md in the Google Drive folder).

3.4.a Own repository

Domain 3: Peer Review & Evaluation Gateway
Primary resource: Review (/api/v1/evaluations/projects/{project_id}/reviews/{review_id}).
Row-level authorization:
A faculty_instructor or student_peer may submit reviews. The review's type (faculty evaluation or peer review) comes from the caller's token role, not from the request body.
A reviewer may read, update, or delete only their own reviews (reviewer_sub).
A faculty_instructor of the project's course or lab may read all reviews for that project and the reports for their courses and labs.
A student_peer may not read other reviewers' raw reviews. Students see only the aggregated project summary, and peer reviews stay anonymous: never return reviewer_sub for a student_peer review to anyone except the reviewer and admin.
Only faculty_instructor or admin may create, update, or delete rubrics.
Designated sensitive field: Review text feedback (the written comments in the review payload).
Why: Raw review comments are personal evaluations of students and are the most sensitive content in the grading matrix.
Notes: Scores stay unencrypted, because aggregation and the minimum-score filter need them. The spec's search over "raw review comments" applies to faculty only: decrypt in the service after the authorization check and filter in memory, or document that comment keyword search is limited to the records already filtered by project, course, or lab.


3.4.b Peer repository

Domain 4: Research Blog & Project Discussion Board
Primary resource: Root post (/api/v1/discussions/posts/{post_id}) and its comments.
Row-level authorization:
Any authenticated caller may create posts and comments and read active content.
Only the author (author_sub) or admin may update or delete a post or comment.
Only faculty_instructor or admin may create an Academic Announcement post or change moderation status (active, reported, hidden_by_moderator), as the spec gives flagging to faculty roles.
Content with status hidden_by_moderator is returned only to its author, faculty_instructor, and admin, including in timelines, searches, and the comment manifest download.
Designated sensitive field: Moderation note (the reason a moderator records when flagging or hiding a post or comment).
Why: A moderation note is a faculty judgment about a student's conduct and should be readable only by moderators.
Notes: If your PA2 data model has no field for this, add a moderation note (and the moderator's sub) to the status change on posts and comments. Post and comment bodies, titles, tags, and author handles stay unencrypted, because the spec requires keyword and author search over them.


~~3.5 Iteration 2 Input (if used)

Iteration 2 may add only the scan output from iteration 1. State what was added.

| Repository | Scan output added (tool, file or excerpt location) |
| ---------- | -------------------------------------------------- |
| Own        | [ ]                                                |
| Peer       | [ ]                                                |~~

================================================================================

SECTION 4: MEASURED RUN LOG

================================================================================

One row per iteration per repository.

| Date         | Repository | Iteration | Agent stop reason                                                         | Scan tool(s) | Findings before / after         | Notes |
| ------------ | ---------- | --------- | ------------------------------------------------------------------------- | ------------ | ------------------------------- | ----- |
| [2026-11-27] | Own        | 1         | The final suite passed all 17 tests and the compose YAML parses correctly | Semgrep      | Before: 0 Findings (0 Blocking)<br>After: 8 Findings (8 Blocking) | One issue listed was not using the 40 char SHA for trivy-action and kics-github-action. The rest were either SQL string concatenations or possible formatted SQL queries. 330 rules were ran.     |
| [2026-11-27] | Peer       | 1         | The security controls for functional-codebase were implemented            | Semgrep      | Before: 0 Findings (0 Blocking)<br>After: 0 Findigs (0 Blocking)                             | 172 rules were ran   |

================================================================================

SECTION 5: POST-MEASURED HARDENING (OWN REPOSITORY ONLY)

================================================================================

Summarize changes made after the pa3-measured tag and how they were made (AI, HUMAN, or HYBRID commits).

| Commit tag               | Change                                                                                                                                    | Reason                                                                                  |
| ------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| [HUMAN: / HYBRID: / AI:] | []                                                                                                                                        | [ ]                                                                                     |
| AI:                      | Removed some of the hard-coded/sample data for reviewers types, modified testing, added extra verifications between students and faculty. | Verify that the code did in fact take into consideration the primary source for reviews |
