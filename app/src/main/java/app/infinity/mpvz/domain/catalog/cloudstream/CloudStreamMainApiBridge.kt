/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * CloudStream API integration for Mpv∞.
 */
package app.infinity.mpvz.domain.catalog.cloudstream

import android.content.Context
import app.infinity.mpvz.domain.catalog.CatalogEpisode
import app.infinity.mpvz.domain.catalog.CatalogMedia
import app.infinity.mpvz.domain.catalog.CatalogMediaType
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import okhttp3.OkHttpClient
import java.io.File

/**
 * Concrete bridge from the official CloudStream MainAPI runtime to the app's provider-neutral
 * catalog. Plugin code is executed only after CloudStreamDexRuntime successfully activates it.
 */
class CloudStreamMainApiBridge(
  context: Context,
  private val pluginDirectory: File,
  httpClient: OkHttpClient,
) : CloudStreamProviderBridge {
  init {
    com.lagradost.cloudstream3.CloudStreamApp.init(context)
    // CloudStream providers use this shared Requests instance for their app.get/app.post helpers.
    app.baseClient = httpClient
  }

  override fun providers(pluginInternalName: String): List<CloudStreamProviderDescriptor> {
    val pluginFile = pluginFile(pluginInternalName)
    return APIHolder.allProviders.toList()
      .filter { it.sourcePlugin == pluginFile }
      .mapNotNull { api ->
        val types = api.supportedTypes.mapNotNull(::toCatalogType).toSet()
        if (types.isEmpty() || api.mainUrl.isBlank() || api.mainUrl == "NONE") return@mapNotNull null
        CloudStreamProviderDescriptor(
          pluginInternalName = pluginInternalName,
          providerId = api.name,
          name = api.name,
          version = "CloudStream 4.9.1",
          language = "en",
          baseUrl = api.mainUrl,
          supportedTypes = types,
        )
      }
  }

  override suspend fun search(
    provider: CloudStreamProviderDescriptor,
    query: String,
    type: CatalogMediaType?,
  ): List<CloudStreamSearchEntry> {
    val api = resolve(provider) ?: return emptyList()
    return api.search(query).orEmpty().mapNotNull { result ->
      val mediaType = toCatalogType(result.type) ?: type ?: return@mapNotNull null
      if (result.url.isBlank() || result.name.isBlank()) return@mapNotNull null
      CloudStreamSearchEntry(
        id = result.url,
        title = result.name,
        type = mediaType,
        posterUrl = result.posterUrl,
        overview = null,
        year = readInt(result, "year"),
        rating = result.score?.toString(),
      )
    }
  }

  override suspend fun latest(
    provider: CloudStreamProviderDescriptor,
    page: Int,
    type: CatalogMediaType?,
  ): List<CloudStreamSearchEntry> {
    val api = resolve(provider) ?: return emptyList()
    if (!api.hasMainPage) return emptyList()
    val requests = api.mainPage.filter { it.name.isNotBlank() && it.data.isNotBlank() }
    if (requests.isEmpty()) return emptyList()
    return requests.flatMap { request ->
      val response = api.getMainPage(
        page.coerceAtLeast(1),
        MainPageRequest(request.name, request.data, request.horizontalImages),
      )
      response?.items.orEmpty().flatMap { section -> section.list }
    }.mapNotNull { result ->
      val mediaType = toCatalogType(result.type) ?: return@mapNotNull null
      if (type != null && mediaType != type) return@mapNotNull null
      if (result.url.isBlank() || result.name.isBlank()) return@mapNotNull null
      CloudStreamSearchEntry(
        id = result.url,
        title = result.name,
        type = mediaType,
        posterUrl = result.posterUrl,
        year = readInt(result, "year"),
        rating = result.score?.toString(),
      )
    }.distinctBy { it.id }
  }

  override suspend fun details(
    provider: CloudStreamProviderDescriptor,
    media: CatalogMedia,
  ): CloudStreamDetailsEntry {
    val api = resolve(provider) ?: return CloudStreamDetailsEntry()
    val response = api.load(media.id) ?: return CloudStreamDetailsEntry()
    val episodes = when (response) {
      is TvSeriesLoadResponse -> response.episodes
      is AnimeLoadResponse -> response.episodes.values.flatten()
      else -> emptyList()
    }
    return CloudStreamDetailsEntry(
      overview = response.plot,
      year = response.year,
      rating = response.score?.toString(),
      episodes = episodes.map(::mapEpisode),
    )
  }

  override suspend fun streams(
    provider: CloudStreamProviderDescriptor,
    media: CatalogMedia,
    episode: CatalogEpisode?,
  ): List<CloudStreamStreamEntry> {
    val api = resolve(provider) ?: return emptyList()
    val response = api.load(media.id) ?: return emptyList()
    val data = episode?.id ?: (response as? MovieLoadResponse)?.dataUrl.orEmpty()
    if (data.isBlank()) return emptyList()

    val streams = mutableListOf<CloudStreamStreamEntry>()
    val pendingSubtitles = mutableListOf<CloudStreamSubtitleEntry>()
    api.loadLinks(
      data = data,
      isCasting = false,
      subtitleCallback = { subtitle: SubtitleFile ->
        // Subtitle files are retained with their request headers for the playback hand-off.
        pendingSubtitles += mapSubtitle(subtitle)
      },
      callback = { link: ExtractorLink ->
        val headers = buildMap {
          putAll(link.headers)
          if (link.referer.isNotBlank()) putIfAbsent("Referer", link.referer)
        }
        streams += CloudStreamStreamEntry(
          url = link.url,
          title = link.name,
          mimeType = runCatching { link.type.getMimeType() }.getOrNull(),
          headers = headers,
          subtitles = pendingSubtitles.toList(),
        )
      },
    )
    pendingSubtitles.clear()
    return streams
  }

  private fun resolve(descriptor: CloudStreamProviderDescriptor): MainAPI? {
    val file = pluginFile(descriptor.pluginInternalName)
    return APIHolder.allProviders.toList().firstOrNull {
      it.sourcePlugin == file && it.name == descriptor.providerId
    }
  }

  private fun pluginFile(internalName: String): String =
    File(pluginDirectory, "$internalName.cs3").absolutePath

  private fun mapEpisode(episode: Episode): CloudStreamEpisodeEntry =
    CloudStreamEpisodeEntry(
      id = episode.data,
      title = episode.name?.takeIf { it.isNotBlank() } ?: "Episode",
      seasonNumber = episode.season,
      episodeNumber = episode.episode,
      overview = episode.description,
    )

  private fun mapSubtitle(subtitle: SubtitleFile): CloudStreamSubtitleEntry =
    CloudStreamSubtitleEntry(
      url = subtitle.url,
      language = subtitle.lang,
      label = subtitle.lang,
      format = subtitle.url.substringBefore('?').substringAfterLast('.', "").ifBlank { null },
      headers = subtitle.headers.orEmpty(),
    )

  private fun readInt(target: Any, property: String): Int? =
    runCatching {
      val suffix = property.replaceFirstChar { it.uppercase() }
      target.javaClass.methods.firstOrNull { it.name == "get$suffix" && it.parameterCount == 0 }
        ?.invoke(target) as? Int
    }.getOrNull()

  private fun toCatalogType(type: TvType?): CatalogMediaType? = when (type) {
    TvType.Movie, TvType.AnimeMovie -> CatalogMediaType.MOVIE
    TvType.TvSeries, TvType.Cartoon, TvType.AsianDrama -> CatalogMediaType.SERIES
    TvType.Anime, TvType.OVA -> CatalogMediaType.ANIME
    else -> null
  }
}
