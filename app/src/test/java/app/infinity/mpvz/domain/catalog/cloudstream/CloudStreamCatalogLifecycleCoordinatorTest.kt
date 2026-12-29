/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import app.infinity.mpvz.domain.catalog.CatalogMediaType
import app.infinity.mpvz.domain.catalog.CatalogProviderRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudStreamCatalogLifecycleCoordinatorTest {
  @Test
  fun activationRegistersProvidersAndUnloadRemovesThem() {
    val descriptor = descriptor()
    val registry = CatalogProviderRegistry()
    val coordinator = CloudStreamCatalogLifecycleCoordinator(
      CloudStreamCatalogAdapter(FakeBridge(descriptor)),
      registry,
    )

    val report = coordinator.onPluginActivated("sample")
    assertEquals(listOf("sample:provider"), report.registeredProviderIds)
    assertEquals(1, registry.all().size)
    assertEquals(setOf("sample:provider"), coordinator.registeredProviderIds("sample"))

    assertTrue(coordinator.onPluginUnloaded("sample"))
    assertTrue(registry.all().isEmpty())
    assertTrue(coordinator.registeredProviderIds("sample").isEmpty())
    assertFalse(coordinator.onPluginUnloaded("sample"))
  }

  @Test
  fun repeatedActivationReconcilesInsteadOfDuplicatingProviders() {
    val registry = CatalogProviderRegistry()
    val coordinator = CloudStreamCatalogLifecycleCoordinator(
      CloudStreamCatalogAdapter(FakeBridge(descriptor())),
      registry,
    )

    coordinator.onPluginActivated("sample")
    coordinator.onPluginActivated("sample")

    assertEquals(1, registry.all().size)
  }

  @Test
  fun activationRejectsInvalidPluginName() {
    val coordinator = CloudStreamCatalogLifecycleCoordinator(
      CloudStreamCatalogAdapter(FakeBridge(descriptor())),
      CatalogProviderRegistry(),
    )
    val failure = runCatching { coordinator.onPluginActivated("../sample") }.exceptionOrNull()
    assertTrue(failure is IllegalArgumentException)
  }

  private fun descriptor() = CloudStreamProviderDescriptor(
    pluginInternalName = "sample",
    providerId = "provider",
    name = "Sample",
    version = "1",
    language = "en",
    baseUrl = "https://example.org",
    supportedTypes = setOf(CatalogMediaType.MOVIE),
  )

  private class FakeBridge(
    private val provider: CloudStreamProviderDescriptor,
  ) : CloudStreamProviderBridge {
    override fun providers(pluginInternalName: String) =
      if (pluginInternalName == provider.pluginInternalName) listOf(provider) else emptyList()

    override suspend fun search(
      provider: CloudStreamProviderDescriptor,
      query: String,
      type: CatalogMediaType?,
    ) = emptyList<CloudStreamSearchEntry>()

    override suspend fun details(
      provider: CloudStreamProviderDescriptor,
      media: app.infinity.mpvz.domain.catalog.CatalogMedia,
    ) = CloudStreamDetailsEntry()

    override suspend fun streams(
      provider: CloudStreamProviderDescriptor,
      media: app.infinity.mpvz.domain.catalog.CatalogMedia,
      episode: app.infinity.mpvz.domain.catalog.CatalogEpisode?,
    ) = emptyList<CloudStreamStreamEntry>()
  }
}
