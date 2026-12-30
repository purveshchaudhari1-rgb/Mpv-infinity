/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import app.infinity.mpvz.domain.catalog.CatalogEpisode
import app.infinity.mpvz.domain.catalog.CatalogMedia
import app.infinity.mpvz.domain.catalog.CatalogMediaDetails
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import app.infinity.mpvz.domain.catalog.CatalogProvider
import app.infinity.mpvz.domain.catalog.CatalogProviderManifest
import app.infinity.mpvz.domain.catalog.CatalogStream
import app.infinity.mpvz.domain.catalog.CatalogSubtitle
import java.net.URI

/**
 * Host-neutral representation of a provider registered by a CloudStream plugin.
 *
 * These DTOs are intentionally independent of CloudStream-owned classes. A versioned ABI
 * implementation must translate the real MainAPI/ExtractorApi surface into this boundary.
 */
data class CloudStreamProviderDescriptor(
  val pluginInternalName: String,
  val providerId: String,
  val name: String,
  val version: String,
  val language: String,
  val baseUrl: String,
  val supportedTypes: Set<CatalogMediaType>,
)

data class CloudStreamSearchEntry(
  val id: String,
  val title: String,
  val type: CatalogMediaType,
  val posterUrl: String? = null,
  val backdropUrl: String? = null,
  val overview: String? = null,
  val year: Int? = null,
  val rating: String? = null,
)

data class CloudStreamEpisodeEntry(
  val id: String,
  val title: String,
  val seasonNumber: Int? = null,
  val episodeNumber: Int? = null,
  val overview: String? = null,
)

data class CloudStreamDetailsEntry(
  val overview: String? = null,
  val year: Int? = null,
  val rating: String? = null,
  val episodes: List<CloudStreamEpisodeEntry> = emptyList(),
)

data class CloudStreamSubtitleEntry(
  val url: String,
  val language: String? = null,
  val label: String? = null,
  val format: String? = null,
  val headers: Map<String, String> = emptyMap(),
)

data class CloudStreamStreamEntry(
  val url: String,
  val title: String,
  val mimeType: String? = null,
  val headers: Map<String, String> = emptyMap(),
  val subtitles: List<CloudStreamSubtitleEntry> = emptyList(),
)

/**
 * Implemented by the selected, versioned CloudStream ABI runtime.
 *
 * Implementations must preserve cancellation and must not return until callbacks for the
 * requested operation have completed. The current DEX runtime does not implement this SPI yet.
 */
interface CloudStreamProviderBridge {
  fun providers(pluginInternalName: String): List<CloudStreamProviderDescriptor>

  suspend fun search(
    provider: CloudStreamProviderDescriptor,
    query: String,
    type: CatalogMediaType?,
  ): List<CloudStreamSearchEntry>

  suspend fun latest(
    provider: CloudStreamProviderDescriptor,
    page: Int,
    type: CatalogMediaType?,
  ): List<CloudStreamSearchEntry> = emptyList()

  suspend fun details(
    provider: CloudStreamProviderDescriptor,
    media: CatalogMedia,
  ): CloudStreamDetailsEntry

  suspend fun streams(
    provider: CloudStreamProviderDescriptor,
    media: CatalogMedia,
    episode: CatalogEpisode?,
  ): List<CloudStreamStreamEntry>
}

/**
 * Converts one registered CloudStream MainAPI provider into the app's existing catalog contract.
 * The existing CatalogStream.toPlaybackItem() remains the only MPV playback mapping.
 */
class CloudStreamCatalogProvider(
  private val descriptor: CloudStreamProviderDescriptor,
  private val bridge: CloudStreamProviderBridge,
) : CatalogProvider {
  override val manifest = CatalogProviderManifest(
    id = "${descriptor.pluginInternalName}:${descriptor.providerId}",
    name = descriptor.name,
    version = descriptor.version,
    language = descriptor.language.ifBlank { "en" },
    baseUrl = descriptor.baseUrl,
    supportedTypes = descriptor.supportedTypes,
  )

  override suspend fun search(
    query: String,
    type: CatalogMediaType?,
  ): List<CatalogMedia> =
    bridge.search(descriptor, query, type).mapNotNull { entry ->
      if (entry.id.isBlank() || entry.title.isBlank()) return@mapNotNull null
      CatalogMedia(
        id = entry.id,
        providerId = manifest.id,
        title = entry.title,
        type = entry.type,
        posterUrl = entry.posterUrl?.takeIf(::isSafeHttpUrl),
        backdropUrl = entry.backdropUrl?.takeIf(::isSafeHttpUrl),
        overview = entry.overview,
        year = entry.year,
        rating = entry.rating,
      )
    }

  override suspend fun latest(page: Int, type: CatalogMediaType?): List<CatalogMedia> =
    bridge.latest(descriptor, page, type).mapNotNull { entry ->
      if (entry.id.isBlank() || entry.title.isBlank()) return@mapNotNull null
      CatalogMedia(
        id = entry.id,
        providerId = manifest.id,
        title = entry.title,
        type = entry.type,
        posterUrl = entry.posterUrl?.takeIf(::isSafeHttpUrl),
        backdropUrl = entry.backdropUrl?.takeIf(::isSafeHttpUrl),
        overview = entry.overview,
        year = entry.year,
        rating = entry.rating,
      )
    }

  override suspend fun details(media: CatalogMedia): CatalogMediaDetails {
    require(media.providerId == manifest.id) { "Media belongs to a different provider" }
    val details = bridge.details(descriptor, media)
    return CatalogMediaDetails(
      media = media.copy(
        overview = details.overview ?: media.overview,
        year = details.year ?: media.year,
        rating = details.rating ?: media.rating,
      ),
      episodes = details.episodes.map { episode ->
        CatalogEpisode(
          id = episode.id,
          title = episode.title,
          seasonNumber = episode.seasonNumber,
          episodeNumber = episode.episodeNumber,
          overview = episode.overview,
        )
      },
    )
  }

  override suspend fun streams(
    media: CatalogMedia,
    episode: CatalogEpisode?,
  ): List<CatalogStream> {
    require(media.providerId == manifest.id) { "Media belongs to a different provider" }
    return bridge.streams(descriptor, media, episode).mapNotNull { stream ->
      if (!isSafeHttpUrl(stream.url) || !areSafeHeaders(stream.headers)) return@mapNotNull null
      CatalogStream(
        url = stream.url,
        title = stream.title.ifBlank { "Direct" },
        mimeType = stream.mimeType,
        headers = stream.headers,
        subtitles = stream.subtitles.mapNotNull { subtitle ->
          if (!isSafeHttpUrl(subtitle.url)) return@mapNotNull null
          CatalogSubtitle(
            url = subtitle.url,
            language = subtitle.language,
            label = subtitle.label,
            format = subtitle.format,
            headers = subtitle.headers,
          )
        },
      )
    }
  }
}

/** Creates catalog adapters for every MainAPI provider registered by one activated plugin. */
class CloudStreamCatalogAdapter(
  private val bridge: CloudStreamProviderBridge,
) {
  data class AdaptationResult(
    val providers: List<CatalogProvider>,
    val rejectedProviderCount: Int,
  )

  fun adapt(pluginInternalName: String): AdaptationResult {
    val descriptors = bridge.providers(pluginInternalName)
    val accepted = descriptors.filter { descriptor ->
      descriptor.pluginInternalName == pluginInternalName &&
        descriptor.providerId.isNotBlank() &&
        descriptor.name.isNotBlank() &&
        isSafeHttpUrl(descriptor.baseUrl, requireHttps = true) &&
        descriptor.supportedTypes.isNotEmpty()
    }.distinctBy { it.providerId }

    return AdaptationResult(
      providers = accepted.map { descriptor -> CloudStreamCatalogProvider(descriptor, bridge) },
      rejectedProviderCount = descriptors.size - accepted.size,
    )
  }

  fun providers(pluginInternalName: String): List<CatalogProvider> =
    adapt(pluginInternalName).providers
}

/** Reject non-web schemes, malformed authorities, embedded credentials and header injection. */
private fun isSafeHttpUrl(value: String, requireHttps: Boolean = false): Boolean =
  runCatching {
    val uri = URI(value.trim())
    val scheme = uri.scheme?.lowercase()
    (scheme == "https" || (!requireHttps && scheme == "http")) &&
      !uri.host.isNullOrBlank() &&
      uri.userInfo == null &&
      uri.port <= 65535
  }.getOrDefault(false)

private fun areSafeHeaders(headers: Map<String, String>): Boolean =
  headers.all { (name, value) ->
    name.isNotBlank() &&
      name.all { it.isLetterOrDigit() || it in "!#$%&'*+-.^_|~" } &&
      value.none { it == '\r' || it == '\n' }
  }
