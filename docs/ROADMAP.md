# Roadmap

Owner approved the following on 2026-11-27. Recording does not authorize implementation.

| Version | Scope | Status |
| --- | --- | --- |
| v0.0.1 | Dedicated ChatGPT client: multiple tabs with one live WebView, navigation/refresh, Position Manager, durable state, security hardening, separate package IDs, CI, engine-neutral seam | Design approved and recorded; implementation pending |
| v0.0.2 | Experimental Mozilla GeckoView variant using the same shared UI/state/security logic; side-by-side tests plus owner feedback and compatibility fixes | Planned; see docs/design/V0.0.2_GECKOVIEW.md |
| v0.0.3 | Memory/performance optimization from measurements | Provisional |
| v0.1.0 | First stable release after validation | Provisional |

v0.0.1: [approved design](design/V0.0.1.md). v0.0.2: [approved experiment direction](design/V0.0.2_GECKOVIEW.md).
Do not bundle two engines in one APK, change primary engine, or advance milestones without owner approval. Reassess later milestones using measured results.
