/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import app.infinity.mpvz.preferences.preference.PreferenceStore
import java.net.URI

/**
 * Persists user-added CloudStream repository manifest URLs.
 *
 * URLs are normalized and restricted to HTTPS before they are stored. The repository client
 * remains responsible for validating the remote manifest and plugin-list contents.
 */
class CloudStreamRepositoryStore(
  preferences: PreferenceStore,
) {
  private val repositories = preferences.getStringSet(KEY_REPOSITORIES, DEFAULT_REPOSITORIES)

  @Synchronized
  fun list(): List<String> = repositories.get().asSequence()
    .map(::normalizeUrl)
    .distinct()
    .sorted()
    .toList()

  @Synchronized
  fun add(url: String): List<String> {
    val normalized = normalizeUrl(url)
    repositories.set(repositories.get() + normalized)
    return list()
  }

  @Synchronized
  fun remove(url: String): List<String> {
    val normalized = normalizeUrl(url)
    repositories.set(repositories.get() - normalized)
    return list()
  }

  private fun normalizeUrl(value: String): String {
    val normalized = value.trim()
    val uri = URI(normalized)
    require(
      uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        uri.fragment == null,
    ) { "CloudStream repository URL must be a valid HTTPS URL" }
    return normalized
  }

  private companion object {
    const val KEY_REPOSITORIES = "cloudstream_repository_urls"
    val DEFAULT_REPOSITORIES = setOf(
      "https://raw.githubusercontent.com/admknight/CloudstreamExtensions/refs/heads/master/repo.json",
      "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json",
    )
  }
}
