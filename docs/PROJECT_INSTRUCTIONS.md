# Project instructions

## Purpose
WebGPT Custom is a dedicated lightweight ChatGPT Android browser, not a general-purpose browser. Prioritize usability for long parallel conversations, minimum resident memory, privacy and security, simple maintenance and minimal runtime dependencies. Only one live browsing view/session at a time; inactive tabs are data, not hidden browser instances. Do not promise OS-level immediate memory reclamation or server-side generation continuity.

## Governance
Public repository Adrian-RB/webgpt-custom; default branch master. Upstream qomarhsn/WebGPT v2.0.1 at ea812a1752431b031de689b98a4176ef7b36a89a; preserve GPL-3.0-or-later license and attribution. Keep the owner-approved design and roadmap authoritative. Design it → Record it → Code it → Do phase 1 → Do phase 2 → Build it → Finalize it. Owner approval controls each stage. Code on isolated development branches; record approved scope on master. Phase 1 comprises completeness, adversarial and tests/integration review. Phase 2 is an independent deep-dive audit against approved requirements and source; disclose reconciliation gaps and findings. Correct and revalidate material findings before advancing. Report PASS/CONDITIONAL/FAIL with exact evidence and checks not run. Do not conflate a source review with a successful build or live test.

## Security and build
No analytics, ad SDKs, remote configuration, hidden background services, extensions, credential collection or private data uploads. Store minimal navigation/position metadata in private app storage; disable backups and release debugging. Never log or publish chat contents, account tokens, credentials, private URLs or device identifiers in test evidence. Use synthetic fixtures for automated tests; real-account verification stays local and owner-controlled. Standard public GitHub-hosted runners for CI; pin actions to reviewed commit SHAs, verify dependencies and keep release signing keys in secrets, separate trusted tag release from untrusted PR builds. Never commit secrets or publish an unapproved release. Record source SHA and APK SHA-256 for builds. Separate development and release package IDs and monotonic version codes.

## Scope discipline
v0.0.1 uses Android System WebView through a small engine-neutral interface; no GeckoView dependency in that APK. GeckoView is an approved experimental v0.0.2 milestone, not authorized for v0.0.1 coding. Avoid speculative architecture, unrelated features and copying WeekBrowser's insecure browser settings.

## Diminishing returns cycle — owner-approved 2026-11-29

**Trigger:** Only an explicit owner request for a diminishing returns cycle authorizes this bounded workflow. It is not automatically triggered by Record it, Code it, a new commit, Phase 1, Phase 2, or Build it. The cycle authorizes confirmed in-scope corrections and focused checks; it does not authorize APK packaging, merging, finalizing, releasing, or scope expansion. Ordinary correction limits and approval gates remain unchanged outside this explicitly invoked workflow.

### Sequence
1. Perform Phase 1 review.
2. Code confirmed, in-scope fixes.
3. Perform another Phase 1 review.
4. Perform Phase 2 audit, maintaining the applicable independent/read-only audit requirements.
5. Code confirmed, in-scope fixes.
6. Perform focused regression checks on the latest corrections.
7. Evaluate the mandatory stopping conditions before starting any further review or correction.

Count each iteration against the maximum as soon as it starts, including interrupted or partial iterations. A review or fix that is part of an iteration does not reset the counter. Record the start time and iteration number at each checkpoint. An explicitly supplied completed review may substitute for its corresponding step if its scope and source are verified; do not repeat it merely to satisfy the sequence.

### Continuation and mandatory stopping conditions
Repeat only if confirmed material defects remain that can reasonably be resolved through source changes without build or runtime evidence. Stop at the earliest of:
- No confirmed critical/high-severity defects remain that prevent meaningful testing.
- Building/testing would be more productive than further source review.
- Remaining findings require runtime evidence for confident resolution.
- Two consecutive reviews identify substantially the same issues.
- Four iterations have been started or completed (hard maximum; no fifth iteration).
- Forty minutes of elapsed active work on the cycle have been reached (ceiling; target duration 20–30 minutes).

Check elapsed time and the remaining budget at every review/correction checkpoint and before starting another iteration. Reserve time to save and report; do not initiate work likely to overrun the ceiling. Where reliable elapsed timing is unavailable, explicitly disclose that limitation, use conservative checkpoints, and enforce the four-iteration limit; the time ceiling is not a reason to extend work. The target duration is not a minimum: stop sooner whenever a stopping condition applies. Neither time nor iteration budgets reset for retries, reworded reviews, handoffs, or partial iterations within the same invocation.

Do not introduce speculative fixes, expand approved scope, repeatedly rewrite functioning code without defect evidence, or continue merely because more theoretical risks, edge cases, or optimizations can be identified. Use focused regression checks instead of a new full review when sufficient. Defer nonblocking improvements. Do not compromise security or data integrity to satisfy a deadline; unresolved material blockers must be reported, not treated as PASS or permission to build.

### Completion
Stop coding/reviewing, preserve and commit the current safe checkpoint (or clearly identify any incomplete work), list unresolved findings and severity, report completed and outstanding validation, iteration count and elapsed time (measured or explicitly estimated), recommend the next logical action, and return control to the owner. A stop is not a PASS or a waiver of any required validation or approval gate. Exceeding either limit or starting another cycle requires fresh explicit owner authorization. Do not silently continue.
