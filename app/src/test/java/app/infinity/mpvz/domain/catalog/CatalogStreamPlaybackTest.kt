/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogStreamPlaybackTest {
  @Test
  fun streamMapsDirectlyToPlaybackItemWithHeadersAndArtwork() {
    val media = CatalogMedia(
      id = "movie-42",
      providerId = "provider-a",
      title = "Example Movie",
      type = CatalogMediaType.MOVIE,
      posterUrl = "https://cdn.example.org/poster.jpg",
    )
    val stream = CatalogStream(
      url = "https://cdn.example.org/video.m3u8",
      title = "1080p",
      mimeType = "application/vnd.apple.mpegurl",
      headers = mapOf("Referer" to "https://example.org", "User-Agent" to "MpvInfinity"),
      subtitles = listOf(
        CatalogSubtitle(
          url = "https://cdn.example.org/en.vtt",
          language = "en",
          label = "English",
          format = "vtt",
        ),
      ),
    )

    val playback = stream.toPlaybackItem(media)

    assertEquals(stream.url, playback.originalUri)
    assertEquals(stream.url, playback.playableUri)
    assertEquals("Example Movie", playback.title)
    assertEquals(stream.mimeType, playback.mimeType)
    assertEquals(stream.headers, playback.headers)
    assertEquals(media.posterUrl, playback.artworkUri)
    assertEquals("provider-a:movie-42::${stream.url.hashCode()}", playback.stableId)
  }

  @Test
  fun episodeStreamCarriesEpisodeTitleAndStableIdentity() {
    val media = CatalogMedia(
      id = "series-7",
      providerId = "provider-b",
      title = "Example Series",
      type = CatalogMediaType.SERIES,
    )
    val episode = CatalogEpisode(
      id = "s1e3",
      title = "The Third Episode",
      seasonNumber = 1,
      episodeNumber = 3,
    )
    val stream = CatalogStream(
      url = "https://cdn.example.org/episode.mp4",
      title = "Direct",
      mimeType = "video/mp4",
    )

    val playback = stream.toPlaybackItem(media, episode)

    assertEquals("Example Series · The Third Episode", playback.title)
    assertEquals("provider-b:series-7:s1e3:${stream.url.hashCode()}", playback.stableId)
    assertEquals(stream.url, playback.playableUri)
  }
}
