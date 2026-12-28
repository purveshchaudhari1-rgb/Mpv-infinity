/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

/**
 * A single Home search response grouped into the media sections shown by Global Search.
 * Empty sections are retained so the UI can render stable Movies / Series / Anime tabs.
 */
data class CatalogGlobalSearchResults(
  val query: String,
  val movies: List<CatalogMedia>,
  val series: List<CatalogMedia>,
  val anime: List<CatalogMedia>,
) {
  val all: List<CatalogMedia>
    get() = movies + series + anime

  val isEmpty: Boolean
    get() = movies.isEmpty() && series.isEmpty() && anime.isEmpty()
}

/**
 * Home-facing search entry point for every registered catalog provider, including providers
 * activated by a supported CloudStream runtime adapter.
 *
 * Provider failures are isolated by [CatalogProviderRegistry.search], so one unavailable
 * extension does not prevent results from other providers being returned.
 */
class CatalogGlobalSearch(
  private val providers: CatalogProviderRegistry,
) {
  suspend fun search(query: String): CatalogGlobalSearchResults {
    val normalized = query.trim()
    if (normalized.isEmpty()) {
      return CatalogGlobalSearchResults(
        query = normalized,
        movies = emptyList(),
        series = emptyList(),
        anime = emptyList(),
      )
    }

    val results = providers.search(normalized)
    return CatalogGlobalSearchResults(
      query = normalized,
      movies = results.filter { it.type == CatalogMediaType.MOVIE },
      series = results.filter { it.type == CatalogMediaType.SERIES },
      anime = results.filter { it.type == CatalogMediaType.ANIME },
    )
  }
}
