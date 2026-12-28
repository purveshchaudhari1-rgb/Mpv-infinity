/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudStreamInstalledPluginStoreTest {
  @get:Rule
  val temporaryFolder = TemporaryFolder()

  @Test
  fun installCopiesValidatedPackageAndListsMetadata() {
    val source = createPackage("Example Provider", "example.ProviderPlugin")
    val store = CloudStreamInstalledPluginStore(temporaryFolder.newFolder("installed"))

    val installed = store.install(source, "example-provider")

    assertTrue(installed.packageFile.isFile)
    assertEquals("Example Provider", installed.manifest.name)
    assertEquals(listOf("example-provider"), store.listInstalled().map { it.internalName })
  }

  @Test
  fun installRejectsPathTraversal() {
    val source = createPackage("Example Provider", "example.ProviderPlugin")
    val store = CloudStreamInstalledPluginStore(temporaryFolder.newFolder("installed"))

    try {
      store.install(source, "../outside")
      throw AssertionError("Expected invalid internal name to be rejected")
    } catch (_: IllegalArgumentException) {
      assertFalse(File(temporaryFolder.root, "outside.cs3").exists())
    }
  }

  @Test
  fun uninstallRemovesOnlySelectedPackage() {
    val source = createPackage("Example Provider", "example.ProviderPlugin")
    val store = CloudStreamInstalledPluginStore(temporaryFolder.newFolder("installed"))
    store.install(source, "example-provider")

    assertTrue(store.uninstall("example-provider"))
    assertTrue(store.listInstalled().isEmpty())
    assertFalse(store.uninstall("example-provider"))
  }

  private fun createPackage(name: String, pluginClassName: String): File {
    val file = temporaryFolder.newFile("fixture.cs3")
    ZipOutputStream(file.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("classes.dex"))
      zip.write(byteArrayOf(0x64, 0x65, 0x78))
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("manifest.json"))
      zip.write("""{"name":"$name","pluginClassName":"$pluginClassName"}""".toByteArray())
      zip.closeEntry()
    }
    return file
  }
}
