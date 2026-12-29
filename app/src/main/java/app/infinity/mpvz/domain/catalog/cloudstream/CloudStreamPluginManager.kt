/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import java.io.File

/**
 * Coordinates package installation, activation, deactivation and DEX cache invalidation.
 * Activation remains conditional on the host providing the CloudStream ABI required by a plugin.
 */
class CloudStreamPluginManager(
  private val store: CloudStreamInstalledPluginStore,
  private val runtime: CloudStreamDexRuntime,
  private val catalogLifecycle: CloudStreamCatalogLifecycleCoordinator? = null,
) {
  fun install(packageFile: File, internalName: String): CloudStreamInstalledPluginStore.InstalledPlugin {
    runtime.invalidate(internalName)
    return store.install(packageFile, internalName)
  }

  fun installed(): List<CloudStreamInstalledPluginStore.InstalledPlugin> = store.listInstalled()

  data class ActivationResult(
    val internalName: String,
    val displayName: String,
    val activated: Boolean,
    val details: String,
  )

  /** Attempts every installed package independently so one broken extension cannot block others. */
  fun loadInstalled(): List<ActivationResult> = store.listInstalled().map { plugin ->
    runCatching { load(plugin.internalName) }
      .fold(
        onSuccess = { report ->
          ActivationResult(
            internalName = plugin.internalName,
            displayName = plugin.manifest.name,
            activated = report.loaded,
            details = report.details,
          )
        },
        onFailure = { error ->
          ActivationResult(
            internalName = plugin.internalName,
            displayName = plugin.manifest.name,
            activated = false,
            details = error.message ?: error.javaClass.simpleName,
          )
        },
      )
  }

  fun activate(internalName: String): ActivationResult {
    val installedPlugin = store.listInstalled().firstOrNull { it.internalName == internalName }
      ?: return ActivationResult(internalName, internalName, false, "Plugin is not installed.")
    return runCatching { load(internalName) }.fold(
      onSuccess = { report ->
        ActivationResult(internalName, installedPlugin.manifest.name, report.loaded, report.details)
      },
      onFailure = { error ->
        ActivationResult(
          internalName,
          installedPlugin.manifest.name,
          false,
          error.message ?: error.javaClass.simpleName,
        )
      },
    )
  }

  fun deactivate(internalName: String): Boolean = unload(internalName)

  fun resolveEntryPoint(internalName: String): CloudStreamDexRuntime.ResolvedPlugin =
    runtime.resolve(internalName)

  fun inspectCompatibility(internalName: String): CloudStreamDexRuntime.CompatibilityReport =
    runtime.inspectCompatibility(internalName)

  fun load(internalName: String): CloudStreamDexRuntime.PluginLoadReport {
    val report = runtime.loadPlugin(internalName)
    if (report.loaded) {
      try {
        catalogLifecycle?.onPluginActivated(internalName)
      } catch (error: Exception) {
        runtime.unloadPlugin(internalName)
        catalogLifecycle?.onPluginUnloaded(internalName)
        throw IllegalStateException(
          "Plugin loaded but its catalog providers could not be registered.",
          error,
        )
      }
    }
    return report
  }

  fun unload(internalName: String): Boolean {
    catalogLifecycle?.onPluginUnloaded(internalName)
    return runtime.unloadPlugin(internalName)
  }

  fun uninstall(internalName: String): Boolean {
    unload(internalName)
    runtime.invalidate(internalName)
    return store.uninstall(internalName)
  }
}
