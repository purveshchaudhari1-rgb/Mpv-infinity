/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import app.infinity.mpvz.ui.player.PlaybackItem
import kotlinx.serialization.Serializable

@Serializable
enum class CatalogMediaType {
  MOVIE,
  SERIES,
  ANIME,
}

@Serializable
data class CatalogProviderManifest(
  val id: String,
  val name: String,
  val version: String,
  val language: String = "en",
  val baseUrl: String,
  val supportedTypes: Set<CatalogMediaType> = CatalogMediaType.entries.toSet(),
)

@Serializable
data class CatalogMedia(
  val id: String,
  val providerId: String,
  val title: String,
  val type: CatalogMediaType,
  val posterUrl: String? = null,
  val backdropUrl: String? = null,
  val overview: String? = null,
  val year: Int? = null,
  val rating: String? = null,
)

@Serializable
data class CatalogEpisode(
  val id: String,
  val title: String,
  val seasonNumber: Int? = null,
  val episodeNumber: Int? = null,
  val overview: String? = null,
)

data class CatalogStream(
  val url: String,
  val title: String,
  val mimeType: String? = null,
  val headers: Map<String, String> = emptyMap(),
  val subtitles: List<CatalogSubtitle> = emptyList(),
)

data class CatalogSubtitle(
  val url: String,
  val language: String? = null,
  val label: String? = null,
  val format: String? = null,
  val headers: Map<String, String> = emptyMap(),
)

data class CatalogMediaDetails(
  val media: CatalogMedia,
  val episodes: List<CatalogEpisode> = emptyList(),
)

interface CatalogProvider {
  val manifest: CatalogProviderManifest

  suspend fun search(query: String, type: CatalogMediaType? = null): List<CatalogMedia>

  /** Provider homepage feed. Providers without a native homepage may return an empty list. */
  suspend fun latest(page: Int = 1, type: CatalogMediaType? = null): List<CatalogMedia> = emptyList()

  suspend fun details(media: CatalogMedia): CatalogMediaDetails

  suspend fun streams(
    media: CatalogMedia,
    episode: CatalogEpisode? = null,
  ): List<CatalogStream>
}

fun CatalogStream.toPlaybackItem(
  media: CatalogMedia,
  episode: CatalogEpisode? = null,
): PlaybackItem {
  val playbackTitle = episode?.let { "${media.title} · ${it.title}" } ?: media.title
  return PlaybackItem.fromUri(
    uri = url,
    stableId = "${media.providerId}:${media.id}:${episode?.id.orEmpty()}:${url.hashCode()}",
    playableUri = url,
    title = playbackTitle,
    mimeType = mimeType,
    headers = headers,
    artworkUri = media.posterUrl,
  )
}
