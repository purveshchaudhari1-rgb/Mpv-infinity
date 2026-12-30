/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * In-memory registry for catalog providers. Provider execution is deliberately kept behind
 * [CatalogProvider], allowing the app to add a sandboxed script adapter without coupling UI
 * code to a particular extension runtime.
 */
class CatalogProviderRegistry {
  private val providers = LinkedHashMap<String, CatalogProvider>()

  @Synchronized
  fun register(provider: CatalogProvider) {
    val manifest = provider.manifest
    require(manifest.id.isNotBlank()) { "Provider id cannot be blank" }
    require(manifest.name.isNotBlank()) { "Provider name cannot be blank" }
    require(manifest.baseUrl.startsWith("https://", ignoreCase = true)) {
      "Provider base URL must use HTTPS"
    }
    providers[manifest.id] = provider
  }

  @Synchronized
  fun unregister(providerId: String): Boolean = providers.remove(providerId) != null

  @Synchronized
  fun get(providerId: String): CatalogProvider? = providers[providerId]

  @Synchronized
  fun all(): List<CatalogProvider> = providers.values.toList()

  suspend fun latest(providerId: String, page: Int = 1, type: CatalogMediaType? = null): List<CatalogMedia> {
    val provider = get(providerId) ?: return emptyList()
    if (type != null && type !in provider.manifest.supportedTypes) return emptyList()
    return try {
      provider.latest(page.coerceAtLeast(1), type)
        .filter { it.id.isNotBlank() && it.title.isNotBlank() && (type == null || it.type == type) }
        .map { if (it.providerId == provider.manifest.id) it else it.copy(providerId = provider.manifest.id) }
        .distinctBy { "${it.providerId}:${it.id}" }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      emptyList()
    }
  }

  suspend fun search(
    query: String,
    type: CatalogMediaType? = null,
  ): List<CatalogMedia> {
    val normalized = query.trim()
    if (normalized.isEmpty()) return emptyList()

    val snapshot = synchronized(this) {
      providers.values.filter { provider ->
        type == null || type in provider.manifest.supportedTypes
      }
    }

    return coroutineScope {
      snapshot.map { provider ->
        async {
          try {
            provider.search(normalized, type)
              .filter { it.id.isNotBlank() && it.title.isNotBlank() }
              .map { result ->
                if (result.providerId == provider.manifest.id) result
                else result.copy(providerId = provider.manifest.id)
              }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (_: Exception) {
            emptyList()
          }
        }
      }.awaitAll().flatten()
        .distinctBy { "${it.providerId}:${it.id}" }
        .sortedWith(
          compareBy<CatalogMedia> { it.title.lowercase() }
            .thenBy { it.providerId },
        )
    }
  }
}
