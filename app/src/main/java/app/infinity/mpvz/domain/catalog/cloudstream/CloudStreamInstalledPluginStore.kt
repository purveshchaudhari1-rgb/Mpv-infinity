/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Stores validated CloudStream packages in app-private storage.
 *
 * This is package management only: installed DEX is not loaded or executed here.
 */
class CloudStreamInstalledPluginStore(
  private val pluginDirectory: File,
) {
  data class InstalledPlugin(
    val internalName: String,
    val manifest: CloudStreamExtensionManifest,
    val packageFile: File,
  )

  @Synchronized
  fun install(sourcePackage: File, internalName: String): InstalledPlugin {
    require(isSafeInternalName(internalName)) { "Invalid plugin internal name" }
    val manifest = validateCloudStreamPackage(sourcePackage)
    require(pluginDirectory.exists() || pluginDirectory.mkdirs()) {
      "Unable to create CloudStream plugin directory"
    }
    require(pluginDirectory.isDirectory) { "Plugin storage path is not a directory" }

    val destination = File(pluginDirectory, "$internalName.cs3")
    require(destination.canonicalFile.parentFile == pluginDirectory.canonicalFile) {
      "Plugin destination escapes the private plugin directory"
    }
    val temporary = File.createTempFile(internalName.padEnd(3, '_') + "-", ".part", pluginDirectory)
    try {
      sourcePackage.inputStream().buffered().use { input ->
        temporary.outputStream().buffered().use { output -> input.copyTo(output) }
      }
      validateCloudStreamPackage(temporary)
      try {
        Files.move(
          temporary.toPath(),
          destination.toPath(),
          StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE,
        )
      } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
      }
    } finally {
      temporary.delete()
    }
    return InstalledPlugin(internalName, manifest, destination)
  }

  @Synchronized
  fun listInstalled(): List<InstalledPlugin> {
    if (!pluginDirectory.isDirectory) return emptyList()
    return pluginDirectory.listFiles { file ->
      file.isFile && file.extension.equals("cs3", ignoreCase = true)
    }.orEmpty().mapNotNull { file ->
      runCatching {
        InstalledPlugin(file.nameWithoutExtension, validateCloudStreamPackage(file), file)
      }.getOrNull()
    }.sortedBy { it.manifest.name.lowercase() }
  }

  @Synchronized
  fun uninstall(internalName: String): Boolean {
    require(isSafeInternalName(internalName)) { "Invalid plugin internal name" }
    val target = File(pluginDirectory, "$internalName.cs3")
    require(target.canonicalFile.parentFile == pluginDirectory.canonicalFile) {
      "Plugin path escapes the private plugin directory"
    }
    return target.isFile && target.delete()
  }

  private fun isSafeInternalName(value: String): Boolean =
    value.isNotBlank() &&
      value != "." &&
      value != ".." &&
      value.matches(Regex("[A-Za-z0-9_.-]{1,120}"))
}
