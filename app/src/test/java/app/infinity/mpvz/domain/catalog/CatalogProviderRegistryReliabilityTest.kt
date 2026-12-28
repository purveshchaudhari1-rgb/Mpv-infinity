/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogProviderRegistryReliabilityTest {
  private fun provider(
    id: String,
    supportedTypes: Set<CatalogMediaType> = CatalogMediaType.entries.toSet(),
    searchBlock: suspend (String, CatalogMediaType?) -> List<CatalogMedia> = { _, _ -> emptyList() },
  ) = object : CatalogProvider {
    override val manifest =
      CatalogProviderManifest(
        id = id,
        name = "Provider $id",
        version = "1.0",
        baseUrl = "https://example.org",
        supportedTypes = supportedTypes,
      )

    override suspend fun search(query: String, type: CatalogMediaType?) = searchBlock.invoke(query, type)
    override suspend fun details(media: CatalogMedia) = CatalogMediaDetails(media)
    override suspend fun streams(media: CatalogMedia, episode: CatalogEpisode?) = emptyList<CatalogStream>()
  }

  @Test
  fun failingProviderDoesNotHideHealthyProviderResults() = runBlocking {
    val registry = CatalogProviderRegistry()
    registry.register(provider("broken") { _, _ -> error("extension unavailable") })
    registry.register(
      provider("healthy") { _, _ ->
        listOf(CatalogMedia("1", "healthy", "Working result", CatalogMediaType.MOVIE))
      },
    )

    val results = registry.search("sample")

    assertEquals(listOf("Working result"), results.map { it.title })
  }

  @Test
  fun requestedTypeSkipsProvidersThatDoNotDeclareSupport() = runBlocking {
    val registry = CatalogProviderRegistry()
    var unsupportedProviderCalled = false
    registry.register(
      provider(
        id = "movies-only",
        supportedTypes = setOf(CatalogMediaType.MOVIE),
      ) { _, _ ->
        unsupportedProviderCalled = true
        emptyList()
      },
    )

    val results = registry.search("sample", CatalogMediaType.ANIME)

    assertTrue(results.isEmpty())
    assertTrue(!unsupportedProviderCalled)
  }

  @Test
  fun invalidAndDuplicateResultsAreRemoved() = runBlocking {
    val registry = CatalogProviderRegistry()
    registry.register(
      provider("provider") { _, _ ->
        listOf(
          CatalogMedia("same", "provider", "First", CatalogMediaType.MOVIE),
          CatalogMedia("same", "provider", "Duplicate", CatalogMediaType.MOVIE),
          CatalogMedia("", "provider", "Missing id", CatalogMediaType.MOVIE),
          CatalogMedia("blank-title", "provider", " ", CatalogMediaType.MOVIE),
        )
      },
    )

    val results = registry.search("sample")

    assertEquals(listOf("First"), results.map { it.title })
  }
}
