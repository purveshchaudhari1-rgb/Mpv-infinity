/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CloudStreamRepositoryClientTest {
  private val client = CloudStreamRepositoryClient()

  @Test
  fun repositoryManifestDecodesCloudStreamFields() {
    val manifest = Json.decodeFromString<CloudStreamRepository>(
      """
      {
        "name": "Example repository",
        "description": "Test repository",
        "manifestVersion": 1,
        "pluginLists": ["https://example.org/plugins.json"],
        "iconUrl": "https://example.org/icon.png"
      }
      """.trimIndent(),
    )

    assertEquals("Example repository", manifest.name)
    assertEquals(1, manifest.manifestVersion)
    assertEquals(listOf("https://example.org/plugins.json"), manifest.pluginLists)
    assertEquals("https://example.org/icon.png", manifest.iconUrl)
  }

  @Test
  fun pluginManifestDecodesOptionalMetadata() {
    val plugin = Json.decodeFromString<CloudStreamPluginInfo>(
      """
      {
        "url": "https://example.org/sample.cs3",
        "version": 3,
        "apiVersion": 1,
        "name": "Sample",
        "internalName": "sample",
        "authors": ["Example"],
        "fileSize": 1234,
        "fileHash": "sha256-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "jarUrl": "https://example.org/sample.jar",
        "jarHash": "sha256-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        "jarFileSize": 5678
      }
      """.trimIndent(),
    )

    assertEquals("sample", plugin.internalName)
    assertEquals(3, plugin.version)
    assertEquals(1234L, plugin.fileSize)
    assertEquals("https://example.org/sample.jar", plugin.jarUrl)
    assertEquals("sha256-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", plugin.jarHash)
    assertEquals(5678L, plugin.jarFileSize)
    assertEquals(1, plugin.authors.size)
  }

  @Test
  fun adamKnightMegaRepoPluginEntriesDecodeCloudStreamMetadata() {
    // Metadata shape sampled from the public Adam Knight Mega Repo plugins.json.
    // This fixture tests JSON compatibility only; it does not download or execute a plugin.
    val plugins = Json.decodeFromString<List<CloudStreamPluginInfo>>(
      """
      [
        {
          "url": "https://raw.githubusercontent.com/example/provider/movie.cs3",
          "status": 1,
          "version": 2,
          "name": "[Arabic] Example",
          "internalName": "example",
          "authors": ["Repository maintainer"],
          "fileSize": 31166,
          "repositoryUrl": "https://github.com/example/providers",
          "language": "ar",
          "tvTypes": ["TvSeries", "Movie"],
          "iconUrl": "https://example.org/icon.png",
          "apiVersion": 1,
          "fileHash": "sha256-c94b00a5faf005851769037c2f2158117fdcf0faa015a52ba42beab05aa2f8aa"
        }
      ]
      """.trimIndent(),
    )

    val plugin = plugins.single()
    assertEquals("example", plugin.internalName)
    assertEquals("[Arabic] Example", plugin.name)
    assertEquals(1, plugin.status)
    assertEquals(1, plugin.apiVersion)
    assertEquals("ar", plugin.language)
    assertEquals(listOf("TvSeries", "Movie"), plugin.tvTypes)
    assertEquals(31166L, plugin.fileSize)
    assertEquals(
      "sha256-c94b00a5faf005851769037c2f2158117fdcf0faa015a52ba42beab05aa2f8aa",
      plugin.fileHash,
    )
  }

  @Test
  fun validCs3ArchiveMustContainDexAndPluginManifest() {
    val packageFile = File.createTempFile("cloudstream-valid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(byteArrayOf(0x64, 0x65, 0x78))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write("""{"name":"Sample","pluginClassName":"sample.Plugin"}""".toByteArray())
        zip.closeEntry()
      }
      assertEquals("Sample", validateCloudStreamPackage(packageFile).name)
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun pluginManifestVersionIsDecodedForUpdateChecks() {
    val packageFile = File.createTempFile("cloudstream-version-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(byteArrayOf(0x64, 0x65, 0x78))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write("""{"name":"Sample","pluginClassName":"sample.Plugin","version":7}""".toByteArray())
        zip.closeEntry()
      }
      assertEquals(7, validateCloudStreamPackage(packageFile).version)
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun emptyDexEntryIsRejected() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write("""{"name":"Sample","pluginClassName":"sample.Plugin"}""".toByteArray())
        zip.closeEntry()
      }
      assertThrows(IllegalArgumentException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun oversizedPluginManifestIsRejectedBeforeJsonParsing() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(byteArrayOf(0x64, 0x65, 0x78))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write(ByteArray(1024 * 1024 + 1) { 0x20 })
        zip.closeEntry()
      }
      assertThrows(IllegalArgumentException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun arbitraryZipWithoutDexIsRejectedAsCs3Package() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("index.html"))
        zip.write("not a plugin".toByteArray())
        zip.closeEntry()
      }
      assertThrows(IllegalArgumentException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun pluginManifestWithoutEntryClassIsRejected() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(byteArrayOf(0x64, 0x65, 0x78))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write("""{"name":"Sample"}""".toByteArray())
        zip.closeEntry()
      }
      assertThrows(IllegalArgumentException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun malformedPluginClassNameIsRejected() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      ZipOutputStream(packageFile.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(byteArrayOf(0x64, 0x65, 0x78))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write("""{"name":"Sample","pluginClassName":"not a class"}""".toByteArray())
        zip.closeEntry()
      }
      assertThrows(IllegalArgumentException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun nonArchiveDownloadIsRejectedAsCs3Package() {
    val packageFile = File.createTempFile("cloudstream-invalid-", ".cs3")
    try {
      packageFile.writeText("<html>download failed</html>")
      assertThrows(java.util.zip.ZipException::class.java) {
        validateCloudStreamPackage(packageFile)
      }
    } finally {
      packageFile.delete()
    }
  }

  @Test
  fun repositoryUrlMustUseHttps() {
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { client.loadRepository("http://example.org/repository.json") }
    }
  }

  @Test
  fun pluginListUrlMustUseHttps() {
    val repository =
      CloudStreamRepository(
        name = "Example",
        manifestVersion = 1,
        pluginLists = listOf("http://example.org/plugins.json"),
      )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { client.loadPlugins(repository) }
    }
  }

  @Test
  fun pluginDownloadUrlMustUseHttpsBeforeWritingFiles() {
    val plugin =
      CloudStreamPluginInfo(
        url = "http://example.org/sample.cs3",
        version = 1,
        name = "Sample",
        internalName = "sample",
      )
    val destination = File(System.getProperty("java.io.tmpdir"), "cloudstream-client-test")

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { client.downloadPlugin(plugin, destination) }
    }
    assertEquals(false, File(destination, "sample.cs3").exists())
  }
}
