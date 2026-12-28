/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import java.io.File

/**
 * Coordinates package lifecycle and DEX cache invalidation.
 *
 * This is intentionally not a CloudStream API implementation: resolving a DEX entry point does
 * not make an extension executable until the matching CloudStream ABI is supplied.
 */
class CloudStreamPluginManager(
  private val store: CloudStreamInstalledPluginStore,
  private val runtime: CloudStreamDexRuntime,
) {
  fun install(packageFile: File, internalName: String): CloudStreamInstalledPluginStore.InstalledPlugin {
    runtime.invalidate(internalName)
    return store.install(packageFile, internalName)
  }

  fun installed(): List<CloudStreamInstalledPluginStore.InstalledPlugin> = store.listInstalled()

  fun resolveEntryPoint(internalName: String): CloudStreamDexRuntime.ResolvedPlugin =
    runtime.resolve(internalName)

  fun inspectCompatibility(internalName: String): CloudStreamDexRuntime.CompatibilityReport =
    runtime.inspectCompatibility(internalName)

  fun load(internalName: String): CloudStreamDexRuntime.PluginLoadReport =
    runtime.loadPlugin(internalName)

  fun unload(internalName: String): Boolean = runtime.unloadPlugin(internalName)

  fun uninstall(internalName: String): Boolean {
    runtime.invalidate(internalName)
    return store.uninstall(internalName)
  }
}
