/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.nuvio

import app.infinity.mpvz.domain.catalog.CatalogEpisode
import app.infinity.mpvz.domain.catalog.CatalogMedia
import app.infinity.mpvz.domain.catalog.CatalogMediaDetails
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import app.infinity.mpvz.domain.catalog.CatalogProvider
import app.infinity.mpvz.domain.catalog.CatalogProviderManifest
import app.infinity.mpvz.domain.catalog.CatalogStream
import app.infinity.mpvz.domain.catalog.CatalogSubtitle
import com.dokar.quickjs.quickJs
import com.dokar.quickjs.binding.asyncFunction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Small, host-neutral Nuvio-style JavaScript provider contract.
 *
 * A provider script may expose either global functions or CommonJS exports:
 *   module.exports = { search, latest, details, getStreams }
 *   search(query, mediaType), latest(page, mediaType), details(id, mediaType)
 *   getStreams(tmdbId, mediaType, seasonNumber, episodeNumber)
 *
 * Catalog methods are optional: stream-only Nuvio providers can resolve playback links,
 * but cannot populate the Home latest feed unless they implement latest().
 *
 * This is intentionally not a CloudStream .cs3 runtime. It executes JavaScript only and does
 * not expose Android APIs, filesystem access, reflection, or arbitrary native bindings.
 */
class NuvioJsProviderRuntime(
  private val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(25, TimeUnit.SECONDS)
    .followRedirects(true)
    .build(),
  private val json: Json = Json { ignoreUnknownKeys = true },
) {
  suspend fun search(
    source: String,
    query: String,
    type: CatalogMediaType?,
  ): List<JsSearchResult> {
    val queryLiteral = json.encodeToString(query)
    val typeLiteral = json.encodeToString(type?.toNuvioType())
    val output = evaluate(source, """
      const provider = globalThis.__mpvProvider || {};
      const searchFn = provider.search || globalThis.search;
      typeof searchFn === "function"
        ? JSON.stringify((await searchFn($queryLiteral, $typeLiteral)) ?? [])
        : "[]"
    """.trimIndent())
    return json.decodeFromString(output)
  }

  suspend fun streams(
    source: String,
    tmdbId: String,
    type: CatalogMediaType,
    episode: CatalogEpisode?,
  ): List<JsStreamResult> {
    val idLiteral = json.encodeToString(tmdbId)
    val typeLiteral = json.encodeToString(type.toNuvioType())
    val seasonLiteral = episode?.seasonNumber?.toString() ?: "null"
    val episodeLiteral = episode?.episodeNumber?.toString() ?: "null"
    val output = evaluate(source, """
      const provider = globalThis.__mpvProvider || {};
      const streamsFn = provider.getStreams || globalThis.getStreams;
      if (typeof streamsFn !== "function") throw new Error("Provider must export getStreams()");
      JSON.stringify((await streamsFn($idLiteral, $typeLiteral, $seasonLiteral, $episodeLiteral)) ?? [])
    """.trimIndent())
    return json.decodeFromString(output)
  }

  suspend fun latest(
    source: String,
    page: Int,
    type: CatalogMediaType,
  ): List<JsSearchResult> {
    val pageLiteral = page.coerceAtLeast(1).toString()
    val typeLiteral = json.encodeToString(type.toNuvioType())
    val output = evaluate(source, """
      const provider = globalThis.__mpvProvider || {};
      const latestFn = provider.latest || provider.getLatest || globalThis.latest || globalThis.getLatest;
      typeof latestFn === "function"
        ? JSON.stringify((await latestFn($pageLiteral, $typeLiteral)) ?? [])
        : "[]"
    """.trimIndent())
    return json.decodeFromString(output)
  }

  private suspend fun evaluate(source: String, expression: String): String =
    withTimeout(EVALUATION_TIMEOUT_MS) {
      withContext(Dispatchers.IO) {
        quickJs {
          memoryLimit = MAX_RUNTIME_MEMORY
          evaluationTimeoutMillis = EVALUATION_TIMEOUT_MS
          asyncFunction("__mpvFetch") { args -> fetchText(args.firstOrNull() as? String ?: error("fetch(url) requires a URL")) }
          evaluate<String>(
            """
              globalThis.fetch = async (url) => {
                const body = await __mpvFetch(String(url));
                return {
                  ok: true,
                  status: 200,
                  text: async () => body,
                  json: async () => JSON.parse(body),
                  headers: { get: () => null }
                };
              };
              // Nuvio providers use CommonJS module.exports. Keep this sandbox isolated:
              // no Node, Android, filesystem, or native module access is exposed.
              const module = { exports: {} };
              const exports = module.exports;
              $source
              globalThis.__mpvProvider = module.exports || {};
              await (async () => {
                const result = await (async () => { $expression })();
                return JSON.stringify(result);
              })()
            """.trimIndent(),
            filename = "provider.js",
          )
        }
      }
    }

  private fun fetchText(value: String): String {
    val uri = URI(value.trim())
    require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
      "Provider network requests must use HTTPS"
    }
    require(uri.userInfo == null && !uri.host.equals("localhost", true) &&
      !uri.host.endsWith(".local", true) && !uri.host.endsWith(".internal", true)) {
      "Provider network target is not allowed"
    }
    val request = Request.Builder().url(uri.toString()).get().build()
    http.newCall(request).execute().use { response ->
      check(response.request.url.isHttps) { "Provider redirect must remain on HTTPS" }
      check(response.isSuccessful) { "Provider request failed: HTTP ${response.code}" }
      val body = requireNotNull(response.body) { "Provider returned an empty response" }
      check(body.contentLength() <= MAX_RESPONSE_BYTES || body.contentLength() == -1L) {
        "Provider response exceeds the 5 MB limit"
      }
      val text = body.string()
      check(text.toByteArray(Charsets.UTF_8).size <= MAX_RESPONSE_BYTES) {
        "Provider response exceeds the 5 MB limit"
      }
      return text
    }
  }

  private companion object {
    const val EVALUATION_TIMEOUT_MS = 15_000L
    const val MAX_RUNTIME_MEMORY = 32L * 1024L * 1024L
    const val MAX_RESPONSE_BYTES = 5 * 1024 * 1024
  }
}

/** Adapts a Nuvio-style JavaScript source file to the app's existing catalog and MPV pipeline. */
class NuvioJsCatalogProvider(
  private val source: String,
  private val runtime: NuvioJsProviderRuntime,
  override val manifest: CatalogProviderManifest,
) : CatalogProvider {
  override suspend fun search(
    query: String,
    type: CatalogMediaType?,
  ): List<CatalogMedia> =
    runtime.search(source, query, type).mapNotNull { result ->
      val id = result.id?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
      val title = result.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
      val mediaType = result.type?.toCatalogType() ?: type ?: CatalogMediaType.MOVIE
      CatalogMedia(
        id = id,
        providerId = manifest.id,
        title = title,
        type = mediaType,
        posterUrl = result.posterUrl?.takeIf(::isSafeWebUrl),
        backdropUrl = result.backdropUrl?.takeIf(::isSafeWebUrl),
        overview = result.overview,
        year = result.year,
        rating = result.rating,
      )
    }

  override suspend fun latest(page: Int, type: CatalogMediaType?): List<CatalogMedia> {
    val selectedType = type ?: return emptyList()
    return runtime.latest(source, page, selectedType).mapNotNull { result ->
      val id = result.id?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
      val title = result.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
      val mediaType = result.type?.toCatalogType() ?: selectedType
      CatalogMedia(
        id = id,
        providerId = manifest.id,
        title = title,
        type = mediaType,
        posterUrl = result.posterUrl?.takeIf(::isSafeWebUrl),
        backdropUrl = result.backdropUrl?.takeIf(::isSafeWebUrl),
        overview = result.overview,
        year = result.year,
        rating = result.rating,
      )
    }
  }

  override suspend fun details(media: CatalogMedia): CatalogMediaDetails {
    require(media.providerId == manifest.id) { "Media belongs to a different provider" }
    return CatalogMediaDetails(media = media)
  }

  override suspend fun streams(
    media: CatalogMedia,
    episode: CatalogEpisode?,
  ): List<CatalogStream> {
    require(media.providerId == manifest.id) { "Media belongs to a different provider" }
    return runtime.streams(source, media.id, media.type, episode).mapNotNull { result ->
      val url = result.url?.takeIf(::isSafeWebUrl) ?: return@mapNotNull null
      val headers = result.headers.orEmpty()
      if (!areSafeHeaders(headers)) return@mapNotNull null
      CatalogStream(
        url = url,
        title = result.name?.takeIf(String::isNotBlank)
          ?: result.title?.takeIf(String::isNotBlank)
          ?: result.quality?.takeIf(String::isNotBlank)
          ?: "Direct",
        mimeType = result.mimeType,
        headers = headers,
        subtitles = result.subtitles.orEmpty().mapNotNull { subtitle ->
          val subtitleUrl = subtitle.url?.takeIf(::isSafeWebUrl) ?: return@mapNotNull null
          CatalogSubtitle(
            url = subtitleUrl,
            language = subtitle.language,
            label = subtitle.label,
            format = subtitle.format,
          )
        },
      )
    }
  }
}

@Serializable
data class JsSearchResult(
  val id: kotlinx.serialization.json.JsonPrimitive? = null,
  val title: String? = null,
  val type: String? = null,
  val posterUrl: String? = null,
  val backdropUrl: String? = null,
  val overview: String? = null,
  val year: Int? = null,
  val rating: String? = null,
)

@Serializable
data class JsStreamResult(
  val url: String? = null,
  val name: String? = null,
  val title: String? = null,
  val quality: String? = null,
  val mimeType: String? = null,
  val headers: Map<String, String>? = null,
  val subtitles: List<JsSubtitleResult>? = null,
)

@Serializable
data class JsSubtitleResult(
  val url: String? = null,
  val language: String? = null,
  val label: String? = null,
  val format: String? = null,
)

private fun CatalogMediaType.toNuvioType(): String = when (this) {
  CatalogMediaType.MOVIE -> "movie"
  CatalogMediaType.SERIES -> "tv"
  CatalogMediaType.ANIME -> "anime"
}

private fun String.toCatalogType(): CatalogMediaType? = when (lowercase()) {
  "movie" -> CatalogMediaType.MOVIE
  "tv", "series", "show" -> CatalogMediaType.SERIES
  "anime" -> CatalogMediaType.ANIME
  else -> null
}

private fun isSafeWebUrl(value: String): Boolean = runCatching {
  val uri = URI(value.trim())
  (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
    !uri.host.isNullOrBlank() && uri.userInfo == null
}.getOrDefault(false)

private fun areSafeHeaders(headers: Map<String, String>): Boolean =
  headers.size <= 64 && headers.all { (name, value) ->
    name.isNotBlank() &&
      name.all { it.isLetterOrDigit() || it in "!#$%&'*+-.^_`|~" } &&
      value.none { it == '\r' || it == '\n' } &&
      value.length <= 8_192
  }


/** Registers/unregisters JS providers in the shared search registry. */
class NuvioJsProviderRegistry(
  private val catalogProviders: app.infinity.mpvz.domain.catalog.CatalogProviderRegistry,
  private val runtime: NuvioJsProviderRuntime,
) {
  @Synchronized
  fun register(manifest: CatalogProviderManifest, source: String) {
    require(source.isNotBlank()) { "Provider JavaScript is empty" }
    catalogProviders.register(NuvioJsCatalogProvider(source, runtime, manifest))
  }

  @Synchronized
  fun unregister(providerId: String): Boolean = catalogProviders.unregister(providerId)
}
