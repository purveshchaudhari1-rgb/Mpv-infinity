/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */
package app.infinity.mpvz.ui.browser.online

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.infinity.mpvz.domain.catalog.CatalogMedia
import app.infinity.mpvz.domain.catalog.CatalogMediaDetails
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import app.infinity.mpvz.domain.catalog.CatalogProvider
import app.infinity.mpvz.domain.catalog.CatalogProviderRegistry
import app.infinity.mpvz.domain.catalog.CatalogStream
import app.infinity.mpvz.domain.catalog.nuvio.NuvioJsProviderManager
import app.infinity.mpvz.domain.catalog.nuvio.RepositoryProviderSummary
import app.infinity.mpvz.ui.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun CatalogProvidersContent() {
  val context = LocalContext.current
  val registry = koinInject<CatalogProviderRegistry>()
  val providerManager = koinInject<NuvioJsProviderManager>()
  val scope = rememberCoroutineScope()
  val preferences = remember(context) {
    context.getSharedPreferences("catalog_provider_home", android.content.Context.MODE_PRIVATE)
  }
  var providers by remember { mutableStateOf<List<CatalogProvider>>(emptyList()) }
  var activationErrors by remember { mutableStateOf<List<String>>(emptyList()) }
  var selectedProviderId by remember { mutableStateOf(preferences.getString("selected_provider", null)) }
  var menuExpanded by remember { mutableStateOf(false) }
  var repositoryUrl by remember { mutableStateOf("https://raw.githubusercontent.com/SA7ANI/cb-providers/main/manifest.json") }
  var providerIdInput by remember { mutableStateOf("") }
  var repositoryError by remember { mutableStateOf<String?>(null) }
  var repositoryUrls by remember { mutableStateOf(providerManager.repositories()) }
  var installedProviders by remember { mutableStateOf(providerManager.installed()) }
  var availableProviders by remember { mutableStateOf<List<RepositoryProviderSummary>>(emptyList()) }
  var browsingRepository by remember { mutableStateOf<String?>(null) }
  var category by remember { mutableIntStateOf(0) }
  var mediaItems by remember { mutableStateOf<List<CatalogMedia>>(emptyList()) }
  var loading by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var selectedMedia by remember { mutableStateOf<CatalogMedia?>(null) }
  var details by remember { mutableStateOf<CatalogMediaDetails?>(null) }
  var streams by remember { mutableStateOf<List<CatalogStream>>(emptyList()) }
  var selectedEpisodeTitle by remember { mutableStateOf<String?>(null) }

  fun refreshProviders() {
    scope.launch {
      loading = true
      error = null
      try {
        activationErrors = withContext(Dispatchers.IO) { providerManager.loadInstalled() }
        providers = withContext(Dispatchers.IO) { registry.all().sortedBy { it.manifest.name.lowercase() } }
        repositoryUrls = providerManager.repositories()
        installedProviders = providerManager.installed()
        val selected = selectedProviderId?.takeIf { id -> providers.any { it.manifest.id == id } }
          ?: providers.firstOrNull()?.manifest?.id
        selectedProviderId = selected
        if (selected != null) preferences.edit().putString("selected_provider", selected).apply()
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load installed providers"
      } finally {
        loading = false
      }
    }
  }

  fun loadLatest(providerId: String, selectedCategory: Int) {
    scope.launch {
      loading = true
      error = null
      mediaItems = emptyList()
      try {
        val type = when (selectedCategory) {
          0 -> CatalogMediaType.MOVIE
          1 -> CatalogMediaType.SERIES
          else -> CatalogMediaType.ANIME
        }
        mediaItems = withContext(Dispatchers.IO) { registry.latest(providerId, 1, type) }
        if (mediaItems.isEmpty()) error = "This provider has no latest ${type.name.lowercase()} feed."
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load latest titles"
      } finally {
        loading = false
      }
    }
  }

  fun loadStreams(media: CatalogMedia, episodeId: String?, episodeTitle: String?) {
    scope.launch {
      loading = true
      error = null
      selectedEpisodeTitle = episodeTitle
      try {
        val provider = registry.get(media.providerId)
          ?: throw IllegalStateException("Provider is no longer active.")
        val episode = details?.episodes?.firstOrNull { it.id == episodeId }
        streams = withContext(Dispatchers.IO) { provider.streams(media, episode) }
        if (streams.isEmpty()) error = "No playable streams were returned."
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load streams"
      } finally {
        loading = false
      }
    }
  }

  fun openMedia(media: CatalogMedia) {
    scope.launch {
      loading = true
      error = null
      selectedMedia = media
      details = null
      streams = emptyList()
      selectedEpisodeTitle = null
      try {
        val provider = registry.get(media.providerId)
          ?: throw IllegalStateException("Provider is no longer active.")
        val loaded = withContext(Dispatchers.IO) { provider.details(media) }
        details = loaded
        if (loaded.episodes.isEmpty()) loadStreams(media, null, null)
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load details"
      } finally {
        loading = false
      }
    }
  }

  fun playStream(media: CatalogMedia, stream: CatalogStream, episodeTitle: String?) {
    val title = episodeTitle?.let { "${media.title} · $it" } ?: media.title
    val intent = Intent(context, PlayerActivity::class.java).apply {
      action = Intent.ACTION_VIEW
      data = Uri.parse(stream.url)
      putExtra("title", title)
      if (stream.headers.isNotEmpty()) {
        putExtra("headers", stream.headers.flatMap { (name, value) -> listOf(name, value) }.toTypedArray())
      }
      if (stream.subtitles.isNotEmpty()) putExtra("subs", stream.subtitles.map { it.url }.toTypedArray())
    }
    context.startActivity(intent)
  }

  LaunchedEffect(Unit) { refreshProviders() }
  LaunchedEffect(selectedProviderId, category, selectedMedia) {
    if (selectedMedia == null && selectedProviderId != null) loadLatest(selectedProviderId!!, category)
  }

  Column(
    Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Providers", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    if (selectedMedia == null) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { menuExpanded = true }, enabled = providers.isNotEmpty()) {
          Text(providers.firstOrNull { it.manifest.id == selectedProviderId }?.manifest?.name ?: "Select provider")
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
          providers.forEach { provider ->
            DropdownMenuItem(
              text = { Text(provider.manifest.name) },
              onClick = {
                selectedProviderId = provider.manifest.id
                preferences.edit().putString("selected_provider", provider.manifest.id).apply()
                menuExpanded = false
              },
            )
          }
        }
        OutlinedButton(onClick = { refreshProviders() }, enabled = !loading) { Text("Refresh") }
      }
      TabRow(selectedTabIndex = category) {
        listOf("Latest Movies", "Latest Series", "Latest Anime").forEachIndexed { index, label ->
          Tab(selected = category == index, onClick = { category = index }, text = { Text(label) })
        }
      }
      if (loading) CircularProgressIndicator()
      if (providers.isEmpty() && !loading) {
        Text("No active JavaScript providers. Add a JSON repository and install a provider.")
      }
      LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(mediaItems, key = { "${it.providerId}:${it.id}" }) { media ->
          Card(Modifier.fillMaxWidth().clickable { openMedia(media) }) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(media.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
              Text(
                listOfNotNull(media.year?.toString(), media.rating).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
              )
              media.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
          }
        }
      }
      activationErrors.forEach { message ->
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
    } else {
      OutlinedButton(onClick = {
        selectedMedia = null
        details = null
        streams = emptyList()
        selectedEpisodeTitle = null
      }) { Text("Back to latest") }
      Text(selectedMedia?.title.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
      details?.media?.overview?.takeIf { it.isNotBlank() }?.let { Text(it) }
      val episodes = details?.episodes.orEmpty()
      if (episodes.isNotEmpty()) {
        Text("Episodes", style = MaterialTheme.typography.titleMedium)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(episodes, key = { it.id }) { episode ->
            Card(Modifier.fillMaxWidth().clickable {
              selectedMedia?.let { loadStreams(it, episode.id, episode.title) }
            }) {
              Text(episode.title, Modifier.padding(12.dp), fontWeight = FontWeight.Medium)
            }
          }
        }
      }
      if (loading) CircularProgressIndicator()
      streams.forEach { stream ->
        val media = selectedMedia ?: return@forEach
        OutlinedButton(onClick = { playStream(media, stream, selectedEpisodeTitle) }, modifier = Modifier.fillMaxWidth()) {
          Text(stream.title)
        }
      }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
  }
}
