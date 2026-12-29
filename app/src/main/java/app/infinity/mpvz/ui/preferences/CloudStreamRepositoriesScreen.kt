/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.ui.preferences

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.infinity.mpvz.domain.catalog.cloudstream.CloudStreamRepositoryManager
import app.infinity.mpvz.presentation.Screen
import app.infinity.mpvz.ui.icons.Icon
import app.infinity.mpvz.ui.icons.Icons
import app.infinity.mpvz.ui.preferences.components.SettingsScaffold as Scaffold
import app.infinity.mpvz.ui.preferences.components.SettingsTopAppBar as TopAppBar
import app.infinity.mpvz.ui.utils.LocalBackStack
import app.infinity.mpvz.ui.utils.LocalShowSettingsBackArrow
import app.infinity.mpvz.ui.utils.popSafely
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
object CloudStreamRepositoriesScreen : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val backStack = LocalBackStack.current
    val manager = koinInject<CloudStreamRepositoryManager>()
    val scope = rememberCoroutineScope()
    val repositories = remember { mutableStateListOf<CloudStreamRepositoryManager.RepositoryContents>() }
    val installed = remember { mutableStateListOf<app.infinity.mpvz.domain.catalog.cloudstream.CloudStreamInstalledPluginStore.InstalledPlugin>() }
    var repositoryUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
      loading = true
      error = null
      try {
        repositories.clear()
        repositories.addAll(manager.refresh())
        installed.clear()
        installed.addAll(manager.installed())
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load repositories"
      } finally {
        loading = false
      }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = "CloudStream repositories",
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary,
            )
          },
          navigationIcon = {
            if (LocalShowSettingsBackArrow.current) {
              IconButton(onClick = { backStack.popSafely() }) {
                Icon(Icons.RoundedFilled.ArrowBack, contentDescription = null)
              }
            }
          },
        )
      },
    ) { padding ->
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "Add a CloudStream repository manifest (.json URL).",
              style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
              value = repositoryUrl,
              onValueChange = { repositoryUrl = it },
              modifier = Modifier.fillMaxWidth(),
              singleLine = true,
              label = { Text("Repository URL") },
              placeholder = { Text("https://…/repo.json") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                enabled = repositoryUrl.isNotBlank() && !loading,
                onClick = {
                  scope.launch {
                    loading = true
                    error = null
                    try {
                      repositories.clear()
                      repositories.addAll(manager.addRepository(repositoryUrl))
                      repositoryUrl = ""
                      installed.clear()
                      installed.addAll(manager.installed())
                    } catch (failure: Exception) {
                      error = failure.message ?: "Unable to add repository"
                    } finally {
                      loading = false
                    }
                  }
                },
              ) { Text("Add repository") }
              OutlinedButton(enabled = !loading, onClick = { scope.launch { refresh() } }) {
                Text("Refresh")
              }
            }
            if (loading) CircularProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
          }
        }

        items(repositories, key = { it.url }) { repository ->
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(repository.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            repository.description?.takeIf { it.isNotBlank() }?.let {
              Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(repository.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            repository.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            repository.plugins.forEach { plugin ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(plugin.name, style = MaterialTheme.typography.bodyMedium)
                  Text(
                    "v${plugin.version} • ${plugin.language ?: "Unknown language"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                  )
                }
                val installedPlugin = installed.firstOrNull { it.internalName == plugin.internalName }
                when {
                  installedPlugin == null -> {
                  OutlinedButton(
                    enabled = !loading,
                    onClick = {
                      scope.launch {
                        loading = true
                        error = null
                        try {
                          val newlyInstalled = manager.install(repository.url, plugin.internalName)
                          installed.add(newlyInstalled)
                        } catch (failure: Exception) {
                          error = failure.message ?: "Plugin installation failed"
                        } finally {
                          loading = false
                        }
                      }
                    },
                  ) { Text("Install") }
                  }
                  installedPlugin != null && plugin.version > (installedPlugin.manifest.version ?: 0) -> {
                    OutlinedButton(
                      enabled = !loading,
                      onClick = {
                        scope.launch {
                          loading = true
                          error = null
                          try {
                            val updated = manager.update(repository.url, plugin.internalName)
                            val index = installed.indexOfFirst { it.internalName == plugin.internalName }
                            if (index >= 0) installed[index] = updated else installed.add(updated)
                          } catch (failure: Exception) {
                            error = failure.message ?: "Plugin update failed"
                          } finally {
                            loading = false
                          }
                        }
                      },
                    ) { Text("Update v${plugin.version}") }
                  }
                  else -> Text(
                    "Installed v${installedPlugin?.manifest?.version ?: "?"}",
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
            OutlinedButton(
              enabled = !loading,
              onClick = { scope.launch { repositories.clear(); repositories.addAll(manager.removeRepository(repository.url)) } },
            ) { Text("Remove repository") }
          }
        }

        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Installed packages", style = MaterialTheme.typography.titleLarge)
            if (installed.isEmpty()) Text("No plugins installed yet.")
            installed.forEach { installedPlugin ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(installedPlugin.manifest.name, modifier = Modifier.weight(1f))
                OutlinedButton(
                  enabled = !loading,
                  onClick = {
                    scope.launch {
                      loading = true
                      error = null
                      try {
                        manager.uninstall(installedPlugin.internalName)
                        installed.removeAll { it.internalName == installedPlugin.internalName }
                      } catch (failure: Exception) {
                        error = failure.message ?: "Plugin uninstall failed"
                      } finally {
                        loading = false
                      }
                    }
                  },
                ) { Text("Uninstall") }
              }
            }
          }
        }
      }
    }
  }
}
