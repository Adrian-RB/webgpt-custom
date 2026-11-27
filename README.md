# WebGPT Custom

A dedicated lightweight Android client for [ChatGPT](https://chatgpt.com), forked from [qomarhsn/WebGPT](https://github.com/qomarhsn/WebGPT) v2.0.1 (upstream commit ea812a1752431b031de689b98a4176ef7b36a89a). GPL-3.0-or-later; see LICENSE and upstream history. Not affiliated with OpenAI.

v0.0.1 development candidate: multiple tabs, one live Android System WebView, Back/Forward/Refresh/Home, Top/Saved/Bottom, private tab checkpoints, shared login per installation and restricted navigation. Inactive tabs are metadata only; switching reloads the selected conversation. No analytics, extensions, or added runtime libraries. Normal site and WebView storage still applies.

Development package com.adrianrb.webgptcustom.dev; release package com.adrianrb.webgptcustom. Android 5.0+ (actual compatibility depends on supported System WebView), SDK 36, Java 17. Manual login; federated login not promised. No unsent draft storage. Switching can interrupt streaming/upload; server-side generation continuity is unverified. Restored history covers known safe GET-like ChatGPT routes, not arbitrary POST/SPA state. Scroll restoration is best effort. HTTPS downloads on supported domains require a user-selected document destination; redirects are checked per hop and no credentials are forwarded. Authenticated/blob downloads are not guaranteed. Keep WebView updated.

Development status and gates: [roadmap](docs/ROADMAP.md), [v0.0.1 design](docs/design/V0.0.1.md), [GeckoView experiment](docs/design/V0.0.2_GECKOVIEW.md). Do not treat the development candidate as a released build. Build and tests are separate validation gates.
