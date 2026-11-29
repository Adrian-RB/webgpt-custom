# Roadmap

Owner approved the following on 2026-11-27. Recording does not authorize implementation.

| Version | Scope | Status |
| --- | --- | --- |
| v0.0.1 | Dedicated ChatGPT client: multiple tabs with one live WebView, navigation/refresh, Position Manager, durable state, security hardening, separate package IDs, CI, engine-neutral seam; owner-approved compact navigation UI revision and optional permanent multi-prefix **project-name** filter (replaces conversation-title filtering) | Navigation UI passed initial device check; v0.0.1.2 project discovery failed; recovery revision approved |
| v0.0.2 | Experimental Mozilla GeckoView variant using the same shared UI/state/security logic; side-by-side tests plus owner feedback and compatibility fixes | Planned; see docs/design/V0.0.2_GECKOVIEW.md |
| v0.0.3 | Memory/performance optimization from measurements | Provisional |
| v0.1.0 | First stable release after validation | Provisional |

v0.0.1: [approved design](design/V0.0.1.md), [approved compact navigation UI revision](design/V0.0.1_NAVIGATION_UI_REVISION.md), [approved permanent project filter](design/V0.0.1_PROJECT_FILTER.md). v0.0.2: [approved experiment direction](design/V0.0.2_GECKOVIEW.md).
The earlier [conversation-title filter](design/V0.0.1_CONVERSATION_FILTER.md) is superseded, retained for historical traceability only. The v0.0.1.1-dev candidate is not the approved project-filter implementation. Next development version: 0.0.1.4-dev (version code 5), preserving the separate v0.0.2 GeckoView milestone.

Do not bundle two engines in one APK, change primary engine, or advance milestones without owner approval. Reassess later milestones using measured results.

## Download compatibility — owner-requested 2026-11-27

- **Planned: user-initiated `blob:` URL downloads (target version TBD).** Fix the Android `Can only download HTTP/HTTPS URIs` failure observed when downloading generated ChatGPT attachments. Handle blob data within the originating trusted engine/session rather than passing the blob URL to DownloadManager. Preserve normal HTTPS downloads and attachment uploads. Use safe destination/filename handling, bounded memory, truthful completion and cancellation/failure cleanup; avoid unrestricted native JavaScript bridges or private-data logging. Validate small and large synthetic ZIP downloads byte-for-byte, cancellation, stale sessions and untrusted origins, plus owner-controlled live ChatGPT attachment downloads. Apply equivalent security and compatibility criteria to the later GeckoView experiment. Detailed design and implementation require separate approval.

## v0.0.1.3 recovery

[Approved project discovery, native landing and diagnostic export](design/V0.0.1.3_PROJECT_DISCOVERY.md). Owner device evidence: blank filtered landing; plus reports no verified matching projects. Membership detection remains unverified.

## v0.0.1.4 emulator diagnostics

[Approved diagnostic-first investigation](design/V0.0.1.4_EMULATOR_TRACE.md). v0.0.1.3 diagnostics exported successfully but detected zero projects; owner confirms login works. Separate read-only discovery from filtering and instrument live local emulator testing.
