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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.infinity.mpvz.domain.catalog.*
import app.infinity.mpvz.domain.catalog.cloudstream.CloudStreamPluginManager
import app.infinity.mpvz.ui.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun CatalogSearchContent() {
  val context = LocalContext.current
  val search = koinInject<CatalogGlobalSearch>()
  val registry = koinInject<CatalogProviderRegistry>()
  val cloudStream = koinInject<CloudStreamPluginManager>()
  val scope = rememberCoroutineScope()
  var query by remember { mutableStateOf("") }
  var results by remember { mutableStateOf(CatalogGlobalSearchResults("", emptyList(), emptyList(), emptyList())) }
  var tab by remember { mutableIntStateOf(0) }
  var selectedMedia by remember { mutableStateOf<CatalogMedia?>(null) }
  var details by remember { mutableStateOf<CatalogMediaDetails?>(null) }
  var selectedEpisode by remember { mutableStateOf<CatalogEpisode?>(null) }
  var streams by remember { mutableStateOf<List<CatalogStream>>(emptyList()) }
  var loading by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var activationErrors by remember { mutableStateOf<List<String>>(emptyList()) }

  fun loadStreams(media: CatalogMedia, episode: CatalogEpisode?) {
    scope.launch {
      loading = true
      error = null
      selectedEpisode = episode
      try {
        val provider = registry.get(media.providerId)
          ?: throw IllegalStateException("Provider is no longer active. Reopen Online Search.")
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
      selectedEpisode = null
      streams = emptyList()
      details = null
      try {
        val provider = registry.get(media.providerId)
          ?: throw IllegalStateException("Provider is no longer active. Reopen Online Search.")
        val loaded = withContext(Dispatchers.IO) { provider.details(media) }
        details = loaded
        if (loaded.episodes.isEmpty()) loadStreams(media, null)
      } catch (failure: Exception) {
        error = failure.message ?: "Unable to load details"
      } finally {
        loading = false
      }
    }
  }

  fun play(stream: CatalogStream) {
    val media = selectedMedia ?: return
    val title = selectedEpisode?.let { "${media.title} · ${it.title}" } ?: media.title
    val intent = Intent(context, PlayerActivity::class.java).apply {
      action = Intent.ACTION_VIEW
      data = Uri.parse(stream.url)
      putExtra("title", title)
      if (stream.headers.isNotEmpty()) {
        putExtra("headers", stream.headers.flatMap { (name, value) -> listOf(name, value) }.toTypedArray())
      }
      if (stream.subtitles.isNotEmpty()) {
        putExtra("subs", stream.subtitles.map { it.url }.toTypedArray())
      }
    }
    context.startActivity(intent)
  }

  Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Online", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    if (selectedMedia == null) {
      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("Search Movies, Series, Anime") },
      )
      Button(enabled = query.isNotBlank() && !loading, onClick = {
        scope.launch {
          loading = true
          error = null
          try {
            activationErrors = withContext(Dispatchers.IO) {
              cloudStream.loadInstalled().filterNot { it.activated }
                .map { "${it.displayName}: ${it.details}" }
            }
            results = withContext(Dispatchers.IO) { search.search(query) }
            tab = 0
          } catch (failure: Exception) {
            error = failure.message ?: "Online search failed"
          } finally {
            loading = false
          }
        }
      }) { Text("Search") }

      activationErrors.forEach { message ->
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
      if (registry.all().isEmpty() && results.query.isNotBlank() && activationErrors.isEmpty()) {
        Text("No providers are active. Check the installed plugin packages.", color = MaterialTheme.colorScheme.error)
      }
      TabRow(selectedTabIndex = tab) {
        listOf("Movies", "Series", "Anime").forEachIndexed { index, label ->
          Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
        }
      }
      val current = when (tab) {
        0 -> results.movies
        1 -> results.series
        else -> results.anime
      }
      if (loading) CircularProgressIndicator()
      if (current.isEmpty() && !loading && results.query.isNotBlank()) Text("No results in this category.")
      LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(current, key = { "${it.providerId}:${it.id}" }) { media ->
          Card(Modifier.fillMaxWidth().clickable { openMedia(media) }) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(media.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
              Text(
                listOfNotNull(media.year?.toString(), media.providerId.substringAfter(':', media.providerId)).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
              )
              media.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
          }
        }
      }
    } else {
      OutlinedButton(onClick = {
        selectedMedia = null
        details = null
        selectedEpisode = null
        streams = emptyList()
        error = null
      }) { Text("Back to results") }
      Text(selectedMedia?.title.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
      details?.media?.overview?.takeIf { it.isNotBlank() }?.let { Text(it) }
      val episodes = details?.episodes.orEmpty()
      if (episodes.isNotEmpty()) {
        Text("Episodes", style = MaterialTheme.typography.titleMedium)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(episodes, key = { it.id }) { episode ->
            Card(Modifier.fillMaxWidth().clickable { selectedMedia?.let { loadStreams(it, episode) } }) {
              Column(Modifier.padding(12.dp)) {
                Text(episode.title, fontWeight = FontWeight.Medium)
                Text(
                  listOfNotNull(episode.seasonNumber?.let { "S$it" }, episode.episodeNumber?.let { "E$it" }).joinToString(" "),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.outline,
                )
              }
            }
          }
        }
      }
      if (loading) CircularProgressIndicator()
      if (streams.isNotEmpty()) {
        Text("Streams", style = MaterialTheme.typography.titleMedium)
        streams.forEach { stream ->
          OutlinedButton(onClick = { play(stream) }, modifier = Modifier.fillMaxWidth()) { Text(stream.title) }
        }
      }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
  }
}
