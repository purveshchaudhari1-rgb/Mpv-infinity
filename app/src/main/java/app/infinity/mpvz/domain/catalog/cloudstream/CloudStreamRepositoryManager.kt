/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.domain.catalog.cloudstream

import java.io.File

/**
 * Application-facing repository workflow: saved manifests -> plugin lists -> verified packages.
 * It deliberately installs packages without activating their DEX until a compatible CloudStream
 * ABI bridge is available in the host.
 */
class CloudStreamRepositoryManager(
  private val repositories: CloudStreamRepositoryStore,
  private val client: CloudStreamRepositoryClient,
  private val plugins: CloudStreamPluginManager,
  private val downloadDirectory: File,
) {
  data class RepositoryContents(
    val url: String,
    val name: String,
    val description: String?,
    val plugins: List<CloudStreamPluginInfo>,
    val error: String? = null,
  )

  suspend fun refresh(): List<RepositoryContents> =
    repositories.list().map { url ->
      runCatching {
        val manifest = client.loadRepository(url)
        RepositoryContents(
          url = url,
          name = manifest.name,
          description = manifest.description,
          plugins = client.loadPlugins(manifest),
        )
      }.fold(
        onSuccess = { it },
        onFailure = { error ->
          RepositoryContents(
            url = url,
            name = url,
            description = null,
            plugins = emptyList(),
            error = error.message ?: error.javaClass.simpleName,
          )
        },
      )
    }

  suspend fun addRepository(url: String): List<RepositoryContents> {
    repositories.add(url)
    return refresh()
  }

  suspend fun removeRepository(url: String): List<RepositoryContents> {
    repositories.remove(url)
    return refresh()
  }

  suspend fun install(repositoryUrl: String, internalName: String): CloudStreamInstalledPluginStore.InstalledPlugin {
    val manifest = client.loadRepository(repositoryUrl)
    val plugin = client.loadPlugins(manifest).firstOrNull { it.internalName == internalName }
      ?: throw IllegalArgumentException("Plugin is not listed by this repository")
    if (!downloadDirectory.exists()) {
      check(downloadDirectory.mkdirs()) { "Unable to create temporary plugin download directory" }
    }
    val downloaded = client.downloadPlugin(plugin, downloadDirectory)
    return try {
      plugins.install(downloaded, plugin.internalName)
    } finally {
      downloaded.delete()
    }
  }

  suspend fun update(
    repositoryUrl: String,
    internalName: String,
  ): CloudStreamInstalledPluginStore.InstalledPlugin = install(repositoryUrl, internalName)

  fun installed(): List<CloudStreamInstalledPluginStore.InstalledPlugin> = plugins.installed()

  fun loadInstalled(): List<CloudStreamPluginManager.ActivationResult> = plugins.loadInstalled()

  fun activate(internalName: String): CloudStreamPluginManager.ActivationResult =
    plugins.activate(internalName)

  fun deactivate(internalName: String): Boolean = plugins.deactivate(internalName)

  fun uninstall(internalName: String): Boolean = plugins.uninstall(internalName)
}
