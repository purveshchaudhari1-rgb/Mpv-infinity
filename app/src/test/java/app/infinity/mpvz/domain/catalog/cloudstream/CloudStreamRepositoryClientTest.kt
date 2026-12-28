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
        "fileHash": "sha256-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      }
      """.trimIndent(),
    )

    assertEquals("sample", plugin.internalName)
    assertEquals(3, plugin.version)
    assertEquals(1234L, plugin.fileSize)
    assertEquals(1, plugin.authors.size)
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
