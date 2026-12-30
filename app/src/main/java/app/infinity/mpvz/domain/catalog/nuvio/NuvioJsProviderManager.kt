/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.nuvio

import android.content.Context
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import app.infinity.mpvz.domain.catalog.CatalogProviderManifest
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI

/**
 * Persistent Nuvio-style JSON repository and JavaScript provider manager.
 *
 * Accepts manifests with either "scrapers" (Nuvio) or "providers" arrays. A repository
 * removal never silently deletes installed providers; uninstall is an explicit operation.
 * No .cs3/Dex loading is performed by this manager.
 */
class NuvioJsProviderManager(
  context: Context,
  private val http: OkHttpClient,
  private val registry: NuvioJsProviderRegistry,
) {
  private val prefs = context.applicationContext.getSharedPreferences("nuvio_js_repositories", Context.MODE_PRIVATE)
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  @Synchronized
  fun repositories(): List<String> =
    runCatching { json.decodeFromString<List<String>>(prefs.getString(KEY_REPOSITORIES, "[]").orEmpty()) }
      .getOrDefault(emptyList())

  @Synchronized
  fun installed(): List<InstalledJsProvider> =
    runCatching { json.decodeFromString<List<InstalledJsProvider>>(prefs.getString(KEY_INSTALLED, "[]").orEmpty()) }
      .getOrDefault(emptyList())

  @Synchronized
  fun addRepository(manifestUrl: String): RepositorySummary {
    val url = normalizeManifestUrl(manifestUrl)
    val manifest = fetchManifest(url)
    val current = repositories()
    if (url !in current) saveRepositories(current + url)
    return RepositorySummary(url, manifest.name, manifest.version, manifest.entries.size)
  }

  @Synchronized
  fun removeRepository(manifestUrl: String): Boolean {
    val url = normalizeManifestUrl(manifestUrl)
    val current = repositories()
    if (url !in current) return false
    saveRepositories(current - url)
    return true
  }

  @Synchronized
  fun repositoryContents(manifestUrl: String): RepositorySummary {
    val url = normalizeManifestUrl(manifestUrl)
    val manifest = fetchManifest(url)
    return RepositorySummary(url, manifest.name, manifest.version, manifest.entries.size)
  }

  @Synchronized
  fun availableProviders(manifestUrl: String): List<RepositoryProviderSummary> {
    val manifest = fetchManifest(normalizeManifestUrl(manifestUrl))
    return manifest.entries.map { entry ->
      RepositoryProviderSummary(entry.id, entry.name, entry.version, entry.enabled, entry.supportedTypes)
    }.sortedBy { it.name.lowercase() }
  }

  @Synchronized
  fun install(repositoryUrl: String, providerId: String): InstalledJsProvider {
    val repoUrl = normalizeManifestUrl(repositoryUrl)
    val repo = fetchManifest(repoUrl)
    val entry = repo.entries.firstOrNull { it.id == providerId }
      ?: error("Provider '$providerId' was not found in this repository")
    val sourceUrl = resolveProviderUrl(repoUrl, entry.filename)
    val source = fetchText(sourceUrl)
    require(source.isNotBlank()) { "Provider JavaScript is empty" }
    val supported = entry.supportedTypes.mapNotNull { it.toCatalogType() }.toSet()
      .ifEmpty { CatalogMediaType.entries.toSet() }
    val manifest = CatalogProviderManifest(
      id = entry.id,
      name = entry.name,
      version = entry.version.ifBlank { repo.version },
      language = entry.contentLanguage.firstOrNull() ?: "en",
      baseUrl = sourceUrl,
      supportedTypes = supported,
    )
    val installed = InstalledJsProvider(
      id = entry.id,
      name = entry.name,
      version = manifest.version,
      repositoryUrl = repoUrl,
      sourceUrl = sourceUrl,
      source = source,
      supportedTypes = supported.map { it.name },
    )
    val updated = installed().filterNot { it.id == entry.id } + installed
    saveInstalled(updated)
    registry.register(manifest, source)
    return installed
  }

  @Synchronized
  fun uninstall(providerId: String): Boolean {
    val current = installed()
    val target = current.firstOrNull { it.id == providerId } ?: return false
    registry.unregister(target.id)
    saveInstalled(current.filterNot { it.id == providerId })
    return true
  }

  @Synchronized
  fun loadInstalled(): List<String> {
    val errors = mutableListOf<String>()
    installed().forEach { item ->
      runCatching {
        val types = item.supportedTypes.mapNotNull { runCatching { CatalogMediaType.valueOf(it) }.getOrNull() }
          .toSet().ifEmpty { CatalogMediaType.entries.toSet() }
        registry.register(
          CatalogProviderManifest(
            id = item.id,
            name = item.name,
            version = item.version,
            baseUrl = item.sourceUrl,
            supportedTypes = types,
          ),
          item.source,
        )
      }.onFailure { errors += "${item.name}: ${it.message ?: "Unable to activate"}" }
    }
    return errors
  }

  private fun fetchManifest(url: String): ParsedRepository {
    val root = json.parseToJsonElement(fetchText(url)) as? JsonObject
      ?: error("Repository manifest must be a JSON object")
    val name = root["name"]?.jsonString() ?: "Provider repository"
    val version = root["version"]?.jsonString() ?: "1"
    val entries = (root["scrapers"] ?: root["providers"]) as? JsonArray
      ?: error("Manifest must contain a 'scrapers' or 'providers' array")
    val providers = entries.mapNotNull { element ->
      val obj = element as? JsonObject ?: return@mapNotNull null
      val id = obj["id"]?.jsonString()?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,100}")) }
        ?: return@mapNotNull null
      val filename = obj["filename"]?.jsonString()?.takeIf(String::isNotBlank)
        ?: return@mapNotNull null
      ParsedProvider(
        id = id,
        name = obj["name"]?.jsonString() ?: id,
        version = obj["version"]?.jsonString() ?: version,
        filename = filename,
        enabled = obj["enabled"]?.jsonBoolean() ?: true,
        supportedTypes = (obj["supportedTypes"] as? JsonArray)?.mapNotNull { it.jsonString() }.orEmpty(),
        contentLanguage = (obj["contentLanguage"] as? JsonArray)?.mapNotNull { it.jsonString() }.orEmpty(),
      )
    }
    return ParsedRepository(name, version, providers)
  }

  private fun fetchText(url: String): String {
    val uri = URI(url)
    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
      "Only HTTPS repository URLs are allowed"
    }
    val request = Request.Builder().url(uri.toString()).get().build()
    http.newCall(request).execute().use { response ->
      check(response.request.url.isHttps) { "Repository redirect must remain on HTTPS" }
      check(response.isSuccessful) { "Repository request failed: HTTP ${response.code}" }
      val body = requireNotNull(response.body) { "Repository returned an empty response" }
      val text = body.string()
      check(text.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) { "Repository file exceeds 5 MB" }
      return text
    }
  }

  private fun normalizeManifestUrl(value: String): String {
    val trimmed = value.trim()
    val uri = URI(trimmed)
    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
      "Enter a valid HTTPS manifest URL"
    }
    return uri.toString()
  }

  private fun resolveProviderUrl(manifestUrl: String, filename: String): String {
    val relative = URI(filename)
    require(!relative.isAbsolute && relative.userInfo == null && !filename.startsWith("//")) {
      "Provider filename must be relative to its repository"
    }
    val resolved = URI(manifestUrl).resolve(relative).normalize()
    require(resolved.scheme.equals("https", true) && resolved.host == URI(manifestUrl).host) {
      "Provider source must stay on the repository host"
    }
    return resolved.toString()
  }

  private fun saveRepositories(values: List<String>) {
    prefs.edit().putString(KEY_REPOSITORIES, json.encodeToString(values.distinct())).apply()
  }

  private fun saveInstalled(values: List<InstalledJsProvider>) {
    prefs.edit().putString(KEY_INSTALLED, json.encodeToString(values)).apply()
  }

  private data class ParsedRepository(val name: String, val version: String, val entries: List<ParsedProvider>)
  private data class ParsedProvider(
    val id: String,
    val name: String,
    val version: String,
    val filename: String,
    val enabled: Boolean,
    val supportedTypes: List<String>,
    val contentLanguage: List<String>,
  )

  private fun kotlinx.serialization.json.JsonElement?.jsonString(): String? =
    (this as? JsonPrimitive)?.contentOrNull

  private fun kotlinx.serialization.json.JsonElement?.jsonBoolean(): Boolean? =
    (this as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

  private fun String.toCatalogType(): CatalogMediaType? = when (lowercase()) {
    "movie" -> CatalogMediaType.MOVIE
    "tv", "series", "show" -> CatalogMediaType.SERIES
    "anime" -> CatalogMediaType.ANIME
    else -> null
  }

  companion object {
    private const val KEY_REPOSITORIES = "repositories"
    private const val KEY_INSTALLED = "installed"
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024
  }
}

@Serializable
data class InstalledJsProvider(
  val id: String,
  val name: String,
  val version: String,
  val repositoryUrl: String,
  val sourceUrl: String,
  val source: String,
  val supportedTypes: List<String>,
)

@Serializable
data class RepositorySummary(
  val url: String,
  val name: String,
  val version: String,
  val providerCount: Int,
)

@Serializable
data class RepositoryProviderSummary(
  val id: String,
  val name: String,
  val version: String,
  val enabledByDefault: Boolean,
  val supportedTypes: List<String>,
)
