/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import app.infinity.mpvz.domain.catalog.CatalogEpisode
import app.infinity.mpvz.domain.catalog.CatalogMedia
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudStreamCatalogAdapterTest {
  private val descriptor = CloudStreamProviderDescriptor(
    pluginInternalName = "sample-plugin",
    providerId = "sample-provider",
    name = "Sample Provider",
    version = "1.0",
    language = "en",
    baseUrl = "https://example.org",
    supportedTypes = setOf(CatalogMediaType.MOVIE, CatalogMediaType.SERIES, CatalogMediaType.ANIME),
  )

  @Test
  fun registeredProviderMapsSearchDetailsEpisodesStreamsAndSubtitles() = runBlocking {
    val bridge = FakeBridge(descriptor)
    val provider = CloudStreamCatalogAdapter(bridge).providers("sample-plugin").single()

    val results = provider.search("space", null)
    assertEquals(1, results.size)
    val media = results.single()
    assertEquals("sample-plugin:sample-provider", media.providerId)
    assertEquals(CatalogMediaType.SERIES, media.type)
    assertEquals("https://example.org/poster.jpg", media.posterUrl)

    val details = provider.details(media)
    assertEquals("A sample series", details.media.overview)
    assertEquals("Episode 1", details.episodes.single().title)
    assertEquals(1, details.episodes.single().seasonNumber)

    val streams = provider.streams(media, details.episodes.single())
    assertEquals("https://cdn.example.org/video.m3u8", streams.single().url)
    assertEquals("https://example.org", streams.single().headers["Referer"])
    assertEquals("English", streams.single().subtitles.single().label)
  }

  @Test
  fun adapterRejectsUntrustedOrIncompleteProviderDescriptors() {
    val invalid = descriptor.copy(
      providerId = "bad",
      baseUrl = "http://example.org",
    )
    val adapter = CloudStreamCatalogAdapter(FakeBridge(invalid))

    assertTrue(adapter.providers("sample-plugin").isEmpty())
  }

  @Test
  fun adapterReportsRejectedDescriptorsAndDuplicateProviderIds() {
    val duplicate = descriptor.copy(name = "Duplicate")
    val invalid = descriptor.copy(
      pluginInternalName = "different-plugin",
      providerId = "foreign",
    )
    val adapter = CloudStreamCatalogAdapter(
      FakeBridge(descriptor, duplicate, invalid),
    )

    val result = adapter.adapt("sample-plugin")

    assertEquals(1, result.providers.size)
    assertEquals(2, result.rejectedProviderCount)
  }

  @Test
  fun providerRejectsMediaOwnedByAnotherProvider() = runBlocking {
    val provider = CloudStreamCatalogAdapter(FakeBridge(descriptor))
      .providers("sample-plugin").single()
    val foreignMedia = CatalogMedia(
      id = "foreign",
      providerId = "other-provider",
      title = "Foreign",
      type = CatalogMediaType.MOVIE,
    )

    val failure = runCatching { provider.details(foreignMedia) }.exceptionOrNull()
    assertTrue(failure is IllegalArgumentException)
  }

  private class FakeBridge(
    private vararg val descriptors: CloudStreamProviderDescriptor,
  ) : CloudStreamProviderBridge {
    override fun providers(pluginInternalName: String) =
      descriptors.filter { it.pluginInternalName == pluginInternalName || it.providerId == "foreign" }

    override suspend fun search(
      provider: CloudStreamProviderDescriptor,
      query: String,
      type: CatalogMediaType?,
    ) = listOf(
      CloudStreamSearchEntry(
        id = "series-1",
        title = "Sample Series",
        type = CatalogMediaType.SERIES,
        posterUrl = "https://example.org/poster.jpg",
      ),
    )

    override suspend fun details(
      provider: CloudStreamProviderDescriptor,
      media: CatalogMedia,
    ) = CloudStreamDetailsEntry(
      overview = "A sample series",
      episodes = listOf(
        CloudStreamEpisodeEntry(
          id = "s1e1",
          title = "Episode 1",
          seasonNumber = 1,
          episodeNumber = 1,
        ),
      ),
    )

    override suspend fun streams(
      provider: CloudStreamProviderDescriptor,
      media: CatalogMedia,
      episode: CatalogEpisode?,
    ) = listOf(
      CloudStreamStreamEntry(
        url = "https://cdn.example.org/video.m3u8",
        title = "1080p",
        mimeType = "application/vnd.apple.mpegurl",
        headers = mapOf("Referer" to "https://example.org"),
        subtitles = listOf(
          CloudStreamSubtitleEntry(
            url = "https://cdn.example.org/en.vtt",
            language = "en",
            label = "English",
            format = "vtt",
          ),
        ),
      ),
    )
  }
}
