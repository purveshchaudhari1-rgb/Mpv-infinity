/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File

/**
 * Isolated entry-point resolver for installed CloudStream DEX packages.
 *
 * This deliberately does not instantiate the plugin. A .cs3 plugin can only be executed safely
 * after the exact CloudStream API ABI (Plugin/MainAPI/extractor contracts and resource handling)
 * is provided by this app. Until then, resolving the class is a diagnostic/runtime preparation
 * step, not a claim of full CloudStream compatibility.
 */
class CloudStreamDexRuntime(
  context: Context,
  private val pluginDirectory: File = File(context.filesDir, "cloudstream/plugins"),
) {
  data class ResolvedPlugin(
    val internalName: String,
    val manifest: CloudStreamExtensionManifest,
    val entryPoint: Class<*>,
  )

  data class CompatibilityReport(
    val internalName: String,
    val entryPointClassName: String,
    val cloudStreamBaseClassFound: Boolean,
    val mainApiClassFound: Boolean,
    val extractorApiClassFound: Boolean,
    val cloudStreamPluginClassFound: Boolean,
    val publicNoArgConstructorFound: Boolean,
    val compatible: Boolean,
    val details: String,
  )

  private val optimizedDirectory = File(context.codeCacheDir, "cloudstream-dex")
  private val parentClassLoader = context.classLoader
  private val loaders = mutableMapOf<String, DexClassLoader>()

  @Synchronized
  fun resolve(internalName: String): ResolvedPlugin {
    require(internalName.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) {
      "Invalid plugin internal name"
    }
    val packageFile = File(pluginDirectory, "$internalName.cs3")
    require(packageFile.isFile) { "CloudStream plugin is not installed" }
    require(packageFile.canonicalFile.parentFile == pluginDirectory.canonicalFile) {
      "Plugin package escapes the private plugin directory"
    }

    val manifest = validateCloudStreamPackage(packageFile)
    require(optimizedDirectory.exists() || optimizedDirectory.mkdirs()) {
      "Unable to create DEX optimization directory"
    }
    require(optimizedDirectory.isDirectory) { "DEX optimization path is not a directory" }

    val loader = loaders.getOrPut(internalName) {
      DexClassLoader(
        packageFile.absolutePath,
        optimizedDirectory.absolutePath,
        null,
        parentClassLoader,
      )
    }
    val entryPoint = try {
      loader.loadClass(manifest.pluginClassName)
    } catch (error: ClassNotFoundException) {
      loaders.remove(internalName)
      throw IllegalStateException(
        "Plugin entry point could not be resolved. The required CloudStream API ABI may be missing.",
        error,
      )
    } catch (error: LinkageError) {
      loaders.remove(internalName)
      throw IllegalStateException(
        "Plugin entry point is incompatible with the available CloudStream API classes.",
        error,
      )
    }
    return ResolvedPlugin(internalName, manifest, entryPoint)
  }

  /**
   * Performs a non-executing ABI preflight. A successful DEX class lookup alone is not enough:
   * the entry point must extend CloudStream BasePlugin and expose a public no-argument constructor.
   */
  @Synchronized
  fun inspectCompatibility(internalName: String): CompatibilityReport {
    val resolved = resolve(internalName)
    val entryPoint = resolved.entryPoint
    val baseClassFound = hasApiClass(CLOUDSTREAM_BASE_PLUGIN_CLASS)
    val mainApiFound = hasApiClass(CLOUDSTREAM_MAIN_API_CLASS)
    val extractorApiFound = hasApiClass(CLOUDSTREAM_EXTRACTOR_API_CLASS)
    val pluginClassFound = hasApiClass(CLOUDSTREAM_PLUGIN_CLASS)
    var current: Class<*>? = entryPoint
    var extendsBaseClass = false
    while (current != null) {
      if (current.name == CLOUDSTREAM_BASE_PLUGIN_CLASS) {
        extendsBaseClass = true
        break
      }
      current = current.superclass
    }
    val hasPublicNoArgConstructor = runCatching {
      entryPoint.getConstructor()
    }.isSuccess
    val compatible = baseClassFound && extendsBaseClass && mainApiFound &&
      extractorApiFound && hasPublicNoArgConstructor
    val missingApi = buildList {
      if (!baseClassFound) add(CLOUDSTREAM_BASE_PLUGIN_CLASS)
      if (!mainApiFound) add(CLOUDSTREAM_MAIN_API_CLASS)
      if (!extractorApiFound) add(CLOUDSTREAM_EXTRACTOR_API_CLASS)
    }
    val details = when {
      !extendsBaseClass ->
        "Entry point does not extend CloudStream BasePlugin."
      missingApi.isNotEmpty() ->
        "CloudStream API classes missing from the host: ${missingApi.joinToString()}."
      !hasPublicNoArgConstructor ->
        "Entry point must expose a public no-argument constructor."
      else ->
        if (!pluginClassFound) "Core API classes are present; optional CloudStream Plugin helper class is absent. Plugin initialization is not run."
        else "Entry point passed the API class and constructor preflight; plugin initialization is not run."
    }
    return CompatibilityReport(
      internalName = internalName,
      entryPointClassName = entryPoint.name,
      cloudStreamBaseClassFound = baseClassFound && extendsBaseClass,
      mainApiClassFound = mainApiFound,
      extractorApiClassFound = extractorApiFound,
      cloudStreamPluginClassFound = pluginClassFound,
      publicNoArgConstructorFound = hasPublicNoArgConstructor,
      compatible = compatible,
      details = details,
    )
  }

  @Synchronized
  fun invalidate(internalName: String) {
    loaders.remove(internalName)
  }

  @Synchronized
  fun invalidateAll() {
    loaders.clear()
  }

  private fun hasApiClass(className: String): Boolean =
    runCatching { Class.forName(className, false, parentClassLoader) }.isSuccess

  private companion object {
    const val CLOUDSTREAM_BASE_PLUGIN_CLASS =
      "com.lagradost.cloudstream3.plugins.BasePlugin"
    const val CLOUDSTREAM_MAIN_API_CLASS = "com.lagradost.cloudstream3.MainAPI"
    const val CLOUDSTREAM_EXTRACTOR_API_CLASS =
      "com.lagradost.cloudstream3.utils.ExtractorApi"
    const val CLOUDSTREAM_PLUGIN_CLASS = "com.lagradost.cloudstream3.plugins.Plugin"
  }
}
