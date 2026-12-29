/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.concurrent.TimeUnit

/**
 * Reads the public JSON repository format used by CloudStream.
 *
 * This layer intentionally handles repository discovery and verified package downloads only.
 * A .cs3 file is executable DEX code; it must not be treated as a JavaScript bundle or loaded
 * until a compatible CloudStream plugin runtime and its licensing boundary are in place.
 */
class CloudStreamRepositoryClient(
  private val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .callTimeout(45, TimeUnit.SECONDS)
    .build(),
  private val json: Json = Json { ignoreUnknownKeys = true },
) {
  suspend fun loadRepository(repositoryUrl: String): CloudStreamRepository =
    withContext(Dispatchers.IO) {
      val url = requireHttpsUrl(repositoryUrl)
      val repository = getJson<CloudStreamRepository>(url)
      require(repository.name.isNotBlank()) { "Repository name is missing" }
      require(repository.manifestVersion >= 1) { "Unsupported repository manifest version" }
      require(repository.pluginLists.isNotEmpty()) { "Repository has no plugin lists" }
      repository.pluginLists.forEach(::requireHttpsUrl)
      repository
    }

  suspend fun loadPlugins(repository: CloudStreamRepository): List<CloudStreamPluginInfo> =
    withContext(Dispatchers.IO) {
      repository.pluginLists
        .flatMap { listUrl -> getJson<List<CloudStreamPluginInfo>>(requireHttpsUrl(listUrl)) }
        .filter { plugin ->
          plugin.internalName.isNotBlank() &&
            plugin.name.isNotBlank() &&
            plugin.status != STATUS_DOWN &&
            plugin.apiVersion == SUPPORTED_API_VERSION &&
            plugin.version > 0
        }
        .distinctBy { it.internalName }
        .sortedBy { it.name.lowercase() }
    }

  /**
   * Downloads a .cs3 package to a temporary file, checks CloudStream's sha256-<hex> hash
   * when supplied, then atomically replaces the destination.
   */
  suspend fun downloadPlugin(
    plugin: CloudStreamPluginInfo,
    destinationDirectory: File,
  ): File = withContext(Dispatchers.IO) {
    val url = requireHttpsUrl(plugin.url)
    require(plugin.internalName.isNotBlank()) { "Plugin internal name is missing" }

    val safeName = plugin.internalName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
    require(safeName.isNotBlank() && safeName != "." && safeName != "..") {
      "Invalid plugin internal name"
    }

    destinationDirectory.mkdirs()
    val destination = File(destinationDirectory, "$safeName.cs3")
    val temporary = File.createTempFile("$safeName-", ".part", destinationDirectory)

    try {
      val request = Request.Builder().url(url).get().build()
      http.newCall(request).execute().use { response ->
        check(response.request.url.isHttps) { "Plugin download redirect must remain on HTTPS" }
        check(response.isSuccessful) { "Plugin download failed: HTTP ${response.code}" }
        val body = requireNotNull(response.body) { "Plugin download returned an empty body" }
        val expectedSize = plugin.fileSize
        if (expectedSize != null && expectedSize > 0) {
          check(expectedSize <= MAX_PLUGIN_BYTES) {
            "Plugin package exceeds the 100 MB limit"
          }
          check(body.contentLength() < 0 || body.contentLength() == expectedSize) {
            "Plugin size does not match repository metadata"
          }
        }
        var downloadedBytes = 0L
        body.byteStream().use { input ->
          temporary.outputStream().buffered().use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
              val count = input.read(buffer)
              if (count < 0) break
              downloadedBytes += count
              check(downloadedBytes <= MAX_PLUGIN_BYTES) {
                "Plugin package exceeds the 100 MB limit"
              }
              output.write(buffer, 0, count)
            }
          }
        }
        if (expectedSize != null && expectedSize > 0) {
          check(downloadedBytes == expectedSize) {
            "Downloaded plugin size does not match repository metadata"
          }
        }
      }

      validateCloudStreamPackage(temporary)

      plugin.fileHash?.takeIf { it.isNotBlank() }?.let { expected ->
        val normalized = expected.removePrefix("sha256-").lowercase()
        require(normalized.matches(Regex("[a-f0-9]{64}"))) { "Invalid plugin SHA-256 metadata" }
        check(sha256(temporary) == normalized) { "Plugin SHA-256 verification failed" }
      }

      try {
        java.nio.file.Files.move(
          temporary.toPath(),
          destination.toPath(),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING,
          java.nio.file.StandardCopyOption.ATOMIC_MOVE,
        )
      } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        java.nio.file.Files.move(
          temporary.toPath(),
          destination.toPath(),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
      }
      destination
    } finally {
      temporary.delete()
    }
  }

  private inline fun <reified T> getJson(url: String): T {
    val request = Request.Builder().url(url).get().build()
    http.newCall(request).execute().use { response ->
      check(response.request.url.isHttps) { "Repository redirect must remain on HTTPS" }
      check(response.isSuccessful) { "Repository request failed: HTTP ${response.code}" }
      val body = requireNotNull(response.body) { "Repository returned an empty response" }
      return json.decodeFromString(body.string())
    }
  }

  private fun requireHttpsUrl(value: String): String {
    val trimmed = value.trim()
    val parsed = java.net.URI(trimmed)
    require(parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()) {
      "CloudStream repository URLs must use HTTPS"
    }
    return trimmed
  }

  private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private companion object {
    const val STATUS_DOWN = 0
    const val SUPPORTED_API_VERSION = 1
    const val MAX_PLUGIN_BYTES = 100L * 1024L * 1024L
  }
}

@Serializable
data class CloudStreamRepository(
  @SerialName("iconUrl") val iconUrl: String? = null,
  val name: String,
  val description: String? = null,
  val manifestVersion: Int,
  val pluginLists: List<String>,
)

@Serializable
data class CloudStreamPluginInfo(
  val url: String,
  val status: Int = 1,
  val version: Int,
  val apiVersion: Int = 1,
  val name: String,
  val internalName: String,
  val authors: List<String> = emptyList(),
  val description: String? = null,
  val repositoryUrl: String? = null,
  val tvTypes: List<String>? = null,
  val language: String? = null,
  @SerialName("iconUrl") val iconUrl: String? = null,
  val fileSize: Long? = null,
  val fileHash: String? = null,
  /**
   * Optional JVM artifact advertised by repositories that publish cross-platform extensions.
   * This app currently installs and validates the Android .cs3 DEX artifact only; the JAR is
   * metadata for future compatibility analysis and is never loaded as executable code here.
   */
  val jarUrl: String? = null,
  val jarHash: String? = null,
  val jarFileSize: Long? = null,
)


/**
 * A CloudStream .cs3 package is an Android archive containing executable DEX bytecode.
 * Reject HTML error pages, arbitrary downloads and incomplete archives before installing them.
 * This validates the container only; it does not load or execute plugin code.
 */
@Serializable
data class CloudStreamExtensionManifest(
  val name: String,
  val pluginClassName: String,
  val requiresResources: Boolean = false,
  val version: Int? = null,
)

private const val MAX_PLUGIN_MANIFEST_BYTES = 1024 * 1024

internal fun validateCloudStreamPackage(file: File): CloudStreamExtensionManifest {
  require(file.isFile && file.length() > 0L) { "CloudStream plugin package is empty" }
  return ZipFile(file).use { archive ->
    val dex = archive.getEntry("classes.dex")
    require(dex != null && !dex.isDirectory && dex.size > 0L) {
      "CloudStream plugin package is missing a non-empty classes.dex"
    }
    val manifest = archive.getEntry("manifest.json")
    require(manifest != null && !manifest.isDirectory) { "CloudStream plugin package is missing manifest.json" }
    val manifestBytes = archive.getInputStream(manifest).use { input ->
      val output = java.io.ByteArrayOutputStream()
      val buffer = ByteArray(8 * 1024)
      var total = 0
      while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= MAX_PLUGIN_MANIFEST_BYTES) {
          "CloudStream plugin manifest exceeds the 1 MB limit"
        }
        output.write(buffer, 0, count)
      }
      output.toByteArray()
    }
    val metadata = Json { ignoreUnknownKeys = true }
      .decodeFromString<CloudStreamExtensionManifest>(manifestBytes.toString(Charsets.UTF_8))
    require(metadata.name.isNotBlank()) { "CloudStream plugin manifest is missing its name" }
    require(metadata.pluginClassName.isNotBlank()) { "CloudStream plugin manifest is missing pluginClassName" }
    require(metadata.pluginClassName.split('.').all { classPart ->
      classPart.matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*"))
    }) {
      "CloudStream plugin manifest has an invalid pluginClassName"
    }
    metadata
  }
}
