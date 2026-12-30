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
import app.infinity.mpvz.domain.catalog.nuvio.NuvioJsProviderManager
import app.infinity.mpvz.domain.catalog.nuvio.InstalledJsProvider
import app.infinity.mpvz.domain.catalog.nuvio.RepositoryProviderSummary
import app.infinity.mpvz.presentation.Screen
import app.infinity.mpvz.ui.icons.Icon
import app.infinity.mpvz.ui.icons.Icons
import app.infinity.mpvz.ui.preferences.components.SettingsScaffold as Scaffold
import app.infinity.mpvz.ui.preferences.components.SettingsTopAppBar as TopAppBar
import app.infinity.mpvz.ui.utils.LocalBackStack
import app.infinity.mpvz.ui.utils.LocalShowSettingsBackArrow
import app.infinity.mpvz.ui.utils.popSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

/**
 * Retains the existing settings route for navigation compatibility, but manages only
 * JSON-manifest JavaScript providers. No .cs3 packages are installed or executed here.
 */
@Serializable
object CloudStreamRepositoriesScreen : Screen {
  @Composable
  override fun Content() {
    val backStack = LocalBackStack.current
    val manager = koinInject<NuvioJsProviderManager>()
    val scope = rememberCoroutineScope()
    val repositories = remember { mutableStateListOf<String>().apply { addAll(manager.repositories()) } }
    val installed = remember { mutableStateListOf<InstalledJsProvider>().apply { addAll(manager.installed()) } }
    var repositoryUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var availableByRepository by remember { mutableStateOf<Map<String, List<RepositoryProviderSummary>>>(emptyMap()) }

    suspend fun refresh() {
      loading = true
      error = null
      try {
        repositories.clear()
        repositories.addAll(manager.repositories())
        installed.clear()
        installed.addAll(manager.installed())
        availableByRepository = repositories.associateWith { url ->
          withContext(Dispatchers.IO) { manager.availableProviders(url) }
        }
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load JavaScript repositories"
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
              text = "JavaScript provider repositories",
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
            Text("Add a Nuvio-style JSON manifest. Providers are downloaded as JavaScript files.", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
              value = repositoryUrl,
              onValueChange = { repositoryUrl = it },
              modifier = Modifier.fillMaxWidth(),
              singleLine = true,
              label = { Text("JSON manifest URL") },
              placeholder = { Text("https://…/manifest.json") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                enabled = repositoryUrl.isNotBlank() && !loading,
                onClick = {
                  scope.launch {
                    loading = true
                    error = null
                    try {
                      withContext(Dispatchers.IO) { manager.addRepository(repositoryUrl) }
                      repositoryUrl = ""
                      refresh()
                    } catch (failure: Exception) {
                      error = failure.message ?: "Unable to add repository"
                      loading = false
                    }
                  }
                },
              ) { Text("Add repository") }
              OutlinedButton(enabled = !loading, onClick = { scope.launch { refresh() } }) { Text("Refresh") }
            }
            if (loading) CircularProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
          }
        }

        items(repositories, key = { it }) { url ->
          Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            availableByRepository[url].orEmpty().forEach { provider ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(provider.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                  Text("${provider.id} · v${provider.version}", style = MaterialTheme.typography.labelSmall)
                  Text(provider.supportedTypes.joinToString(), style = MaterialTheme.typography.labelSmall)
                }
                val current = installed.firstOrNull { it.id == provider.id }
                OutlinedButton(
                  enabled = !loading,
                  onClick = {
                    scope.launch {
                      loading = true
                      error = null
                      try {
                        withContext(Dispatchers.IO) { manager.install(url, provider.id) }
                        installed.clear()
                        installed.addAll(manager.installed())
                      } catch (failure: Exception) {
                        error = failure.message ?: "Provider install/update failed"
                      } finally {
                        loading = false
                      }
                    }
                  },
                ) { Text(if (current == null) "Install" else "Update") }
              }
            }
            OutlinedButton(
              enabled = !loading,
              onClick = {
                runCatching { manager.removeRepository(url) }
                repositories.remove(url)
                availableByRepository = availableByRepository - url
              },
            ) { Text("Remove repository") }
          }
        }

        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Installed JavaScript providers", style = MaterialTheme.typography.titleLarge)
            if (installed.isEmpty()) Text("No providers installed yet.")
            installed.forEach { provider ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(provider.name)
                  Text("v${provider.version}", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                  enabled = !loading,
                  onClick = {
                    manager.uninstall(provider.id)
                    installed.removeAll { it.id == provider.id }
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
