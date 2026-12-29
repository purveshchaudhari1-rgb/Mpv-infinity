/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import app.infinity.mpvz.domain.catalog.CatalogProviderRegistry

/**
 * Keeps the global catalog registry in sync with the provider set exposed by an activated
 * extension. Call [onPluginActivated] only after the runtime's load callback succeeds, and call
 * [onPluginUnloaded] before discarding the plugin class loader.
 *
 * The coordinator deliberately does not load DEX or implement CloudStream ABI methods. It is the
 * lifecycle seam between a concrete, versioned ABI bridge and the app's provider registry.
 */
class CloudStreamCatalogLifecycleCoordinator(
  private val adapter: CloudStreamCatalogAdapter,
  private val registry: CatalogProviderRegistry,
) {
  private val providerIdsByPlugin = mutableMapOf<String, Set<String>>()

  data class RegistrationReport(
    val pluginInternalName: String,
    val registeredProviderIds: List<String>,
    val rejectedProviderCount: Int,
  )

  @Synchronized
  fun onPluginActivated(pluginInternalName: String): RegistrationReport {
    require(pluginInternalName.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) {
      "Invalid plugin internal name"
    }

    // Reconcile atomically from the registry's perspective: remove stale IDs first, then
    // publish the current provider set. If enumeration fails, no stale provider remains.
    unregisterCurrent(pluginInternalName)
    val adaptation = adapter.adapt(pluginInternalName)
    val registeredIds = linkedSetOf<String>()
    try {
      adaptation.providers.forEach { provider ->
        registry.register(provider)
        registeredIds += provider.manifest.id
      }
    } catch (error: Exception) {
      // Roll back partial registration so a failed activation cannot leave a half-visible plugin.
      registeredIds.forEach(registry::unregister)
      throw error
    }
    val ids = registeredIds.toSet()
    providerIdsByPlugin[pluginInternalName] = ids
    return RegistrationReport(
      pluginInternalName = pluginInternalName,
      registeredProviderIds = ids.sorted(),
      rejectedProviderCount = adaptation.rejectedProviderCount,
    )
  }

  @Synchronized
  fun onPluginUnloaded(pluginInternalName: String): Boolean =
    unregisterCurrent(pluginInternalName)

  @Synchronized
  fun registeredProviderIds(pluginInternalName: String): Set<String> =
    providerIdsByPlugin[pluginInternalName].orEmpty()

  private fun unregisterCurrent(pluginInternalName: String): Boolean {
    val ids = providerIdsByPlugin.remove(pluginInternalName) ?: return false
    ids.forEach(registry::unregister)
    return ids.isNotEmpty()
  }
}
