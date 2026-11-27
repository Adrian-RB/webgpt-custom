# Project instructions

## Purpose
WebGPT Custom is a dedicated lightweight ChatGPT Android browser, not a general-purpose browser. Prioritize usability for long parallel conversations, minimum resident memory, privacy and security, simple maintenance and minimal runtime dependencies. Only one live browsing view/session at a time; inactive tabs are data, not hidden browser instances. Do not promise OS-level immediate memory reclamation or server-side generation continuity.

## Governance
Public repository Adrian-RB/webgpt-custom; default branch master. Upstream qomarhsn/WebGPT v2.0.1 at ea812a1752431b031de689b98a4176ef7b36a89a; preserve GPL-3.0-or-later license and attribution. Keep the owner-approved design and roadmap authoritative. Design it → Record it → Code it → Do phase 1 → Do phase 2 → Build it → Finalize it. Owner approval controls each stage. Code on isolated development branches; record approved scope on master. Phase 1 comprises completeness, adversarial and tests/integration review. Phase 2 is an independent deep-dive audit against approved requirements and source; disclose reconciliation gaps and findings. Correct and revalidate material findings before advancing. Report PASS/CONDITIONAL/FAIL with exact evidence and checks not run. Do not conflate a source review with a successful build or live test.

## Security and build
No analytics, ad SDKs, remote configuration, hidden background services, extensions, credential collection or private data uploads. Store minimal navigation/position metadata in private app storage; disable backups and release debugging. Never log or publish chat contents, account tokens, credentials, private URLs or device identifiers in test evidence. Use synthetic fixtures for automated tests; real-account verification stays local and owner-controlled. Standard public GitHub-hosted runners for CI; pin actions to reviewed commit SHAs, verify dependencies and keep release signing keys in secrets, separate trusted tag release from untrusted PR builds. Never commit secrets or publish an unapproved release. Record source SHA and APK SHA-256 for builds. Separate development and release package IDs and monotonic version codes.

## Scope discipline
v0.0.1 uses Android System WebView through a small engine-neutral interface; no GeckoView dependency in that APK. GeckoView is an approved experimental v0.0.2 milestone, not authorized for v0.0.1 coding. Avoid speculative architecture, unrelated features and copying WeekBrowser's insecure browser settings.
