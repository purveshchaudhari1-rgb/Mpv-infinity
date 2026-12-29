# CloudStream ABI inventory — initial pass

**Reference revision:** `recloudstream/cloudstream@dce18a3020423a996d538016a019fe54de27a2f2`  
**Status:** research inventory only; no claim of runtime compatibility.

## Confirmed package and lifecycle contracts

The current extension entry point is declared in the package:
- `com.lagradost.cloudstream3.plugins.BasePlugin`
- `com.lagradost.cloudstream3.plugins.Plugin` (Android app-side helper)
- `com.lagradost.cloudstream3.MainAPI`
- `com.lagradost.cloudstream3.utils.ExtractorApi`

The base plugin registers providers through:
- `BasePlugin.registerMainAPI(MainAPI)`
- `BasePlugin.registerExtractorAPI(ExtractorApi)`

It also exposes `filename`, `load()`, and `beforeUnload()`. The Android `Plugin` helper adds `load(Context)`, `resources`, and UI settings hooks. Resource-bearing plugins therefore need more than a DEX class loader.

## Required catalog call path

For the requested Movies / Series / Anime global search and MPV playback, the minimum end-to-end path is:

1. Parse the repository's `repo.json` and `plugins.json` metadata; download and validate the `.cs3` archive.
2. Resolve the manifest's `pluginClassName` and instantiate the entry point against the exact supported ABI.
3. Run plugin `load` and capture every `MainAPI` registered by the plugin.
4. Invoke provider `search(query)`; map CloudStream search result URL/type/title/poster/year into `CatalogMedia`.
5. Invoke provider `load(url)`; map movie or series metadata and episode identifiers into `CatalogMediaDetails` / `CatalogEpisode`.
6. Invoke `loadLinks(data, isCasting, subtitleCallback, callback)`; map each extractor callback into `CatalogStream`, including URL, referer/headers, MIME/stream type and subtitle callbacks.
7. Convert the selected `CatalogStream` through the existing `CatalogStream.toPlaybackItem()` path and open it in the existing MPV player.
8. On unload, remove provider and extractor registrations, call `beforeUnload`, close plugin resources and invalidate its class loader/cache.

## Repository artifact variants observed

The official `recloudstream/extensions` repository currently publishes plugin-list entries with both:
- an Android `.cs3` URL plus `fileSize` / `fileHash`; and
- optional `.jar` URL plus `jarFileSize` / `jarHash` for cross-platform builds.

The app now retains those optional JAR metadata fields when decoding repository entries, and has a parsing test for them. This is metadata-only: the current installer still downloads and validates the `.cs3` DEX artifact, and does not download or execute the JAR. A JVM JAR must not be assumed to be Android-loadable DEX.

## Compatibility risks that must be handled explicitly

- The upstream `MainAPI.kt` is a large public surface (about 2,500 source lines at the pinned revision), not a tiny interface. Extensions may override additional methods or reference response builders, enums, annotations, settings, network helpers and serialization models.
- `ExtractorApi.kt` is also a large implementation surface with many extractor types and helpers. A plugin may register an extractor or call `loadExtractor` from `loadLinks`; merely defining the class name is not sufficient.
- Kotlin/JVM compatibility depends on exact method descriptors, nullability-related generated methods, suspend-function continuation signatures, constructors, companion/static helpers, and dependency versions.
- The app currently has no CloudStream provider bridge registered with `CatalogProviderRegistry`; the global search aggregator only sees native `CatalogProvider` instances.
- `CloudStreamDexRuntime` currently checks a few class names and a public no-argument constructor. That is only a preflight, not proof that provider registration, network helpers, extractors, or response models work.
- Untrusted extension DEX executes code in the app process. A separate process alone is not a complete sandbox; permission, storage, network, timeouts, crash isolation and user-consent boundaries need design and tests.

## License boundary

The pinned upstream CloudStream repository is GPL-3.0. This project has a custom permission-only root licence for its covered material and separately preserved historical/third-party licences. The app owner's permission does not grant rights to CloudStream-owned code. Do not add the upstream library or copy its implementation unless the rights holder makes an explicit, informed licence/distribution decision. This inventory records public class names and integration requirements; it is not a copy of upstream implementation code.

## Next engineering gate

Before writing compatibility classes, create a legally usable fixture matrix from extensions whose use and testing are authorized. For each fixture, record the DEX-referenced host classes and method descriptors, then select a narrowly versioned API profile. The first profile must be proven with a real plugin through search, details, episodes, link callbacks, subtitles and MPV playback. Unsupported references must fail with a precise compatibility report rather than crash or be marked as supported.
