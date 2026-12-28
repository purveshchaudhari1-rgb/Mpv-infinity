/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.AssertTrue
import org.junit.Test

class CatalogGlobalSearchTest {
  private fun provider(results: List<CatalogMedia>) =
    object : CatalogProvider {
      override val manifest =
        CatalogProviderManifest(
          id = "test",
          name = "Test provider",
          version = "1.0",
          baseUrl = "https://example.org",
        )

      override suspend fun search(query: String, type: CatalogMediaType?) = results
      override suspend fun details(media: CatalogMedia) = CatalogMediaDetails(media)
      override suspend fun streams(media: CatalogMedia, episode: CatalogEpisode?) = emptyList<CatalogStream>()
    }

  @Test
  fun searchGroupsMoviesSeriesAndAnimeAndTrimsQuery() = runBlocking {
    val registry = CatalogProviderRegistry()
    registry.register(
      provider(
        listOf(
          CatalogMedia("m", "test", "Movie", CatalogMediaType.MOVIE),
          CatalogMedia("s", "test", "Series", CatalogMediaType.SERIES),
          CatalogMedia("a", "test", "Anime", CatalogMediaType.ANIME),
        ),
      ),
    )

    val result = CatalogGlobalSearch(registry).search("  query  ")

    assertEquals("query", result.query)
    assertEquals(listOf("Movie"), result.movies.map { it.title })
    assertEquals(listOf("Series"), result.series.map { it.title })
    assertEquals(listOf("Anime"), result.anime.map { it.title })
    assertEquals(3, result.all.size)
    assertFalse(result.isEmpty)
  }

  @Test
  fun blankQueryReturnsEmptyStableSections() = runBlocking {
    val result = CatalogGlobalSearch(CatalogProviderRegistry()).search("   ")

    assertEquals("", result.query)
    assertEquals(true, result.isEmpty)
    assertEquals(true, result.all.isEmpty())
  }
}
