/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import android.content.Context
import com.lagradost.cloudstream3.CommonActivity
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Build
import java.lang.reflect.InvocationTargetException
import com.lagradost.cloudstream3.APIHolder
import dalvik.system.PathClassLoader
import java.io.File

/**
 * Isolated entry-point resolver for installed CloudStream DEX packages.
 *
 * This runtime can instantiate and invoke the standard BasePlugin lifecycle only when the host
 * already supplies the required CloudStream API ABI. It can attach package resources for plugins
 * that request them, but it does not bundle CloudStream classes or provide the complete provider
 * environment and UI integration.
 */
class CloudStreamDexRuntime(
  private val context: Context,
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

  data class PluginLoadReport(
    val internalName: String,
    val entryPointClassName: String,
    val loaded: Boolean,
    val alreadyLoaded: Boolean = false,
    val details: String,
  )

    private val parentClassLoader = context.classLoader
  private val loaders = mutableMapOf<String, PathClassLoader>()
  private val loadedPlugins = mutableMapOf<String, Any>()
  private val pluginAssetManagers = mutableMapOf<String, AssetManager>()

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
    val loader = loaders.getOrPut(internalName) {
      PathClassLoader(packageFile.absolutePath, parentClassLoader)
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
   * Performs a non-executing ABI preflight before any extension code is instantiated.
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

  /**
   * Instantiates and initializes an extension only when the host already provides the required
   * CloudStream ABI. No CloudStream implementation is bundled or copied into this project.
   */
  @Synchronized
  fun loadPlugin(internalName: String): PluginLoadReport {
    loadedPlugins[internalName]?.let { instance ->
      return PluginLoadReport(
        internalName = internalName,
        entryPointClassName = instance.javaClass.name,
        loaded = true,
        alreadyLoaded = true,
        details = "Plugin is already loaded.",
      )
    }
    val compatibility = inspectCompatibility(internalName)
    require(compatibility.compatible) { compatibility.details }
    val resolved = resolve(internalName)
    val instance = try {
      resolved.entryPoint.getConstructor().newInstance()
    } catch (error: ReflectiveOperationException) {
      throw IllegalStateException("CloudStream plugin could not be instantiated.", unwrap(error))
    }
    var pluginAssets: AssetManager? = null
    try {
      resolved.entryPoint.getMethod("setFilename", String::class.java)
        .invoke(instance, File(pluginDirectory, "$internalName.cs3").absolutePath)

      if (resolved.manifest.requiresResources) {
        val cloudStreamPluginClass = Class.forName(CLOUDSTREAM_PLUGIN_CLASS, false, parentClassLoader)
        require(cloudStreamPluginClass.isAssignableFrom(resolved.entryPoint)) {
          "This extension requests resources but does not extend CloudStream Plugin."
        }
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val addAssetPath = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
        val cookie = addAssetPath.invoke(assets, File(pluginDirectory, "$internalName.cs3").absolutePath) as? Int
        require(cookie != null && cookie > 0) {
          "CloudStream plugin resources could not be attached to the package."
        }
        val resources = Resources(
          assets,
          context.resources.displayMetrics,
          context.resources.configuration,
        )
        resolved.entryPoint.getMethod("setResources", Resources::class.java).invoke(instance, resources)
        pluginAssets = assets
      }

      val contextLoad = resolved.entryPoint.methods.firstOrNull { method ->
        method.name == "load" &&
          method.parameterTypes.contentEquals(arrayOf(Context::class.java))
      }
      if (contextLoad != null) {
        contextLoad.invoke(instance, CommonActivity.activity ?: context)
      } else {
        resolved.entryPoint.getMethod("load").invoke(instance)
      }
      loadedPlugins[internalName] = instance
      pluginAssets?.let { pluginAssetManagers[internalName] = it }
      return PluginLoadReport(
        internalName = internalName,
        entryPointClassName = resolved.entryPoint.name,
        loaded = true,
        details = "CloudStream plugin initialization completed.",
      )
    } catch (error: ReflectiveOperationException) {
      runCatching { resolved.entryPoint.getMethod("beforeUnload").invoke(instance) }
      closeAssetManager(pluginAssets)
      throw IllegalStateException("CloudStream plugin initialization failed.", unwrap(error))
    } catch (error: LinkageError) {
      runCatching { resolved.entryPoint.getMethod("beforeUnload").invoke(instance) }
      closeAssetManager(pluginAssets)
      throw IllegalStateException("CloudStream plugin linked against an unavailable API.", error)
    } catch (error: Exception) {
      runCatching { resolved.entryPoint.getMethod("beforeUnload").invoke(instance) }
      closeAssetManager(pluginAssets)
      throw IllegalStateException("CloudStream plugin initialization failed.", error)
    }
  }

  @Synchronized
  fun unloadPlugin(internalName: String): Boolean {
    val instance = loadedPlugins.remove(internalName) ?: return false
    return try {
      instance.javaClass.getMethod("beforeUnload").invoke(instance)
      // Match CloudStream's unload lifecycle: a plugin's providers must not remain visible
      // after its class loader is discarded, even if beforeUnload() does not unregister them.
      val pluginPath = File(pluginDirectory, "$internalName.cs3").absolutePath
      APIHolder.allProviders.removeAll { provider -> provider.sourcePlugin == pluginPath }
      closeAssetManager(pluginAssetManagers.remove(internalName))
      true
    } catch (error: ReflectiveOperationException) {
      closeAssetManager(pluginAssetManagers.remove(internalName))
      throw IllegalStateException("CloudStream plugin unload callback failed.", unwrap(error))
    }
  }

  private fun closeAssetManager(assets: AssetManager?) {
    if (assets != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      runCatching { assets.close() }
    }
  }

  private fun unwrap(error: ReflectiveOperationException): Throwable =
    (error as? InvocationTargetException)?.targetException ?: error

  @Synchronized
  fun invalidate(internalName: String) {
    unloadPlugin(internalName)
    loaders.remove(internalName)
  }

  @Synchronized
  fun invalidateAll() {
    loadedPlugins.keys.toList().forEach(::unloadPlugin)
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
