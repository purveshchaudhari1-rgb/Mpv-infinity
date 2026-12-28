/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CatalogProviderRegistryTest {
  private fun provider(
    id: String,
    results: List<CatalogMedia> = emptyList(),
  ) = object : CatalogProvider {
    override val manifest =
      CatalogProviderManifest(
        id = id,
        name = "Provider $id",
        version = "1.0",
        baseUrl = "https://example.org",
      )

    override suspend fun search(query: String, type: CatalogMediaType?) = results
    override suspend fun details(media: CatalogMedia) = CatalogMediaDetails(media)
    override suspend fun streams(media: CatalogMedia, episode: CatalogEpisode?) = emptyList<CatalogStream>()
  }

  @Test
  fun searchAggregatesProvidersAndNormalizesProviderIdentity() = runBlocking {
    val registry = CatalogProviderRegistry()
    registry.register(
      provider(
        "alpha",
        listOf(CatalogMedia("1", "wrong", "Zeta", CatalogMediaType.MOVIE)),
      ),
    )
    registry.register(
      provider(
        "beta",
        listOf(CatalogMedia("2", "beta", "Alpha", CatalogMediaType.ANIME)),
      ),
    )

    val results = registry.search("sample")

    assertEquals(listOf("Alpha", "Zeta"), results.map { it.title })
    assertEquals(listOf("beta", "alpha"), results.map { it.providerId })
  }

  @Test
  fun blankSearchDoesNotCallProviders() = runBlocking {
    val registry = CatalogProviderRegistry()
    registry.register(provider("alpha"))
    assertEquals(emptyList<CatalogMedia>(), registry.search("   "))
  }

  @Test
  fun providerRequiresHttpsManifestUrl() {
    val registry = CatalogProviderRegistry()
    assertThrows(IllegalArgumentException::class.java) {
      registry.register(
        object : CatalogProvider {
          override val manifest =
            CatalogProviderManifest("insecure", "Insecure", "1", baseUrl = "http://example.org")
          override suspend fun search(query: String, type: CatalogMediaType?) = emptyList<CatalogMedia>()
          override suspend fun details(media: CatalogMedia) = CatalogMediaDetails(media)
          override suspend fun streams(media: CatalogMedia, episode: CatalogEpisode?) = emptyList<CatalogStream>()
        },
      )
    }
  }
}
