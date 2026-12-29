# CloudStream compatibility integration plan

## Current state

The app currently has:
- HTTPS repository manifest retrieval and validated `.cs3` package storage.
- DEX entry-point resolution, ABI preflight, guarded lifecycle calls, and unload handling.
- A provider-neutral catalog model, concurrent global search registry, and direct MPV playback mapping.

The current runtime is **not yet a general CloudStream plugin host**. In particular, the host does not provide the CloudStream API classes and services against which ordinary `.cs3` bytecode was compiled. Passing the current class-presence preflight is not proof that a plugin can search or resolve streams.

## Compatibility decision

Do not bundle or copy CloudStream implementation code into this app while its licensing and distribution compatibility are unresolved. The upstream CloudStream repository is GPL-3.0-or-later; the app's current root terms are custom permission-only terms for covered material, with separate historical and third-party grants. Permission from the app's rights holder does not grant rights to CloudStream-owned code.

The first implementation track is therefore an independently authored, versioned compatibility boundary, driven by the public extension ABI and validated against real plugin artifacts. It must not claim universal compatibility until the required ABI surface and runtime services are present. If broad compatibility requires the official CloudStream library, stop and obtain an explicit licensing decision before integrating it.

## Implementation phases

1. **ABI inventory (no runtime claims):** enumerate the exact public JVM classes, constructors, method descriptors, annotations, response models, and plugin lifecycle callbacks used by target extensions. Record the upstream revision and license notices used as references.
2. **Compatibility fixtures:** obtain legally usable sample `.cs3` packages covering a basic provider, series/episode results, stream extraction, subtitles, and resource-bearing plugins. Inspect DEX references and build a compatibility matrix. Never execute untrusted fixtures in CI.
3. **Minimal host contract:** implement only independently authored API-compatible declarations and host services required by the selected compatibility tier. Keep the ABI package isolated from UI and MPV code. Add explicit version/capability reporting.
4. **Provider adapter:** after plugin activation, discover registered provider instances, adapt search/detail/episode/link results into `CatalogProvider`, and preserve request headers, subtitles, MIME types, referer, and cancellation.
5. **Safety and lifecycle:** enforce package/resource boundaries, network policy, timeouts, per-plugin failure isolation, deterministic unload, and cleanup of provider registrations and resources.
6. **End-to-end verification:** prove install → activate → global search → details/episodes → stream extraction → MPV playback using real fixtures. Test Movies, Series, and Anime categorization and failure isolation.
7. **Release gate:** only call the feature CloudStream-compatible for the exact ABI versions and fixture families that pass. Do not build an APK until requested.

## Non-goals

- Do not silently label a DEX loader as full `.cs3` support.
- Do not port GPL implementation code under the app's custom root terms.
- Do not clear app data, change the application ID, or replace the signing identity as part of this work.
- Do not promise that every community extension works; extensions may depend on undocumented APIs, third-party libraries, or site-specific behavior.

## Adapter implementation status — 2026-12-29

The app now contains an independently authored host-neutral provider SPI and catalog adapter:
- `CloudStreamProviderBridge` is the runtime boundary for enumerating registered providers and invoking search, details, and stream extraction.
- `CloudStreamCatalogProvider` maps provider results, episodes, request headers, MIME types, and subtitles into the existing catalog models.
- `CloudStreamCatalogAdapter` filters invalid provider descriptors and creates one catalog provider per registered MainAPI.
- Unit tests cover mapping, invalid HTTP provider descriptors, and rejecting media owned by another provider.

This is the first integration seam, **not a working CloudStream runtime yet**. No concrete implementation of `CloudStreamProviderBridge` is wired to the DEX runtime or dependency injection. The next gate is to implement the bridge against a legally usable, versioned ABI profile, then register/unregister its adapters as plugins load and unload. Until that exists, installed .cs3 packages do not contribute live results to Home Global Search.
