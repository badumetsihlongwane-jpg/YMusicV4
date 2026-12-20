package io.ymusic.sonora.music

import io.ymusic.dynamicengine.DynamicEngineManager
import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.dynamicengine.yt.musicSearch
import io.ymusic.mediastore.BetterMediaStore
import io.ymusic.ui.largestThumbUrl
import io.ymusic.ui.localArtUrl
import kmpcommon.log.Logger
import kmpcommon.uri.Uri
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

interface MusicSource {
    val provider: MusicProvider

    suspend fun search(query: String, limit: Int = 20): MusicSearchResults

    suspend fun resolve(sourceId: String): SourceMapping?

    suspend fun getAvailability(mapping: SourceMapping): SourceAvailability
}

@OptIn(ExperimentalTime::class)
class LocalMusicSource(
    private val mediaStore: BetterMediaStore,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : MusicSource {
    override val provider: MusicProvider = MusicProvider.LOCAL

    override suspend fun search(query: String, limit: Int): MusicSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MusicSearchResults(query = query)
        val all = mediaStore.allItems()
        val matchingTracks = all.asSequence()
            .filter { item ->
                item.title.contains(trimmed, ignoreCase = true) ||
                    item.artist?.contains(trimmed, ignoreCase = true) == true ||
                    item.album?.contains(trimmed, ignoreCase = true) == true
            }
            .take(limit)
            .map { it.toDomainTrack() }
            .toList()

        val matchingAlbums = all.asSequence()
            .filter { !it.album.isNullOrBlank() && it.album.orEmpty().contains(trimmed, ignoreCase = true) }
            .groupBy { it.album.orEmpty() }
            .entries
            .take(limit)
            .map { (albumName, items) ->
                Album(
                    id = "local:album:$albumName",
                    title = albumName,
                    artist = items.firstNotNullOfOrNull { it.artist },
                    artworkUrl = items.firstNotNullOfOrNull { localArtUrl(it) },
                    year = items.firstNotNullOfOrNull { it.year },
                    trackCount = items.size,
                    provider = MusicProvider.LOCAL,
                )
            }

        val matchingArtists = all.asSequence()
            .filter { !it.artist.isNullOrBlank() && it.artist.orEmpty().contains(trimmed, ignoreCase = true) }
            .groupBy { it.artist.orEmpty() }
            .entries
            .take(limit)
            .map { (artistName, items) ->
                Artist(
                    id = "local:artist:$artistName",
                    name = artistName,
                    artworkUrl = items.firstNotNullOfOrNull { localArtUrl(it) },
                    provider = MusicProvider.LOCAL,
                )
            }

        return MusicSearchResults(
            query = query,
            tracks = matchingTracks,
            albums = matchingAlbums,
            artists = matchingArtists,
        )
    }

    override suspend fun resolve(sourceId: String): SourceMapping? {
        val item = mediaStore.findItemByUri(Uri.parse(sourceId)) ?: return null
        return item.toDomainTrack().sources.firstOrNull { it.provider == MusicProvider.LOCAL }
    }

    override suspend fun getAvailability(mapping: SourceMapping): SourceAvailability {
        val found = mediaStore.findItemByUri(Uri.parse(mapping.uri ?: mapping.sourceId))
        return SourceAvailability(
            mappingKey = mapping.key,
            state = if (found != null) AvailabilityState.AVAILABLE else AvailabilityState.UNAVAILABLE,
            checkedAtMs = nowMs(),
            errorCode = if (found != null) null else "file_missing",
        )
    }
}

@OptIn(ExperimentalTime::class)
class YouTubeMusicSource(
    private val engines: DynamicEngineManager,
    private val logger: Logger? = null,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : MusicSource {
    override val provider: MusicProvider = MusicProvider.YOUTUBE_MUSIC

    override suspend fun search(query: String, limit: Int): MusicSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MusicSearchResults(query = query)
        val page = engines.musicSearch(query = trimmed, logger = logger?.fork("sonora-ytm-search"))
        val tracks = mutableListOf<Track>()
        val albums = mutableListOf<Album>()
        val artists = mutableListOf<Artist>()
        val playlists = mutableListOf<MusicPlaylist>()

        for (section in page.sections) {
            for (item in section.items) {
                when (item.kind) {
                    YtFeedItem.KIND_VIDEO -> {
                        if (tracks.size < limit) tracks += item.toDomainTrack(MusicProvider.YOUTUBE_MUSIC)
                    }
                    YtFeedItem.KIND_CHANNEL -> {
                        if (artists.size < limit) {
                            artists += Artist(
                                id = item.id,
                                name = item.title,
                                subtitle = item.subtitleLine1,
                                artworkUrl = item.thumbs.largestThumbUrl(),
                                url = item.url,
                                provider = MusicProvider.YOUTUBE_MUSIC,
                            )
                        }
                    }
                    YtFeedItem.KIND_PLAYLIST -> {
                        val isAlbum = item.subtitleLine1?.contains("Album", ignoreCase = true) == true ||
                            item.subtitleLine1?.contains("EP", ignoreCase = true) == true ||
                            item.subtitleLine1?.contains("Single", ignoreCase = true) == true
                        if (isAlbum && albums.size < limit) {
                            albums += Album(
                                id = item.id,
                                title = item.title,
                                artist = item.subtitleLine1,
                                artworkUrl = item.thumbs.largestThumbUrl(),
                                url = item.url,
                                provider = MusicProvider.YOUTUBE_MUSIC,
                            )
                        } else if (playlists.size < limit) {
                            playlists += MusicPlaylist(
                                id = item.id,
                                title = item.title,
                                description = item.subtitleLine1,
                                artworkUrl = item.thumbs.largestThumbUrl(),
                                url = item.url,
                                provider = MusicProvider.YOUTUBE_MUSIC,
                            )
                        }
                    }
                }
            }
        }
        return MusicSearchResults(
            query = query,
            tracks = RecordingMatcher.mergeRecordings(tracks),
            albums = albums,
            artists = artists,
            playlists = playlists,
        )
    }

    override suspend fun resolve(sourceId: String): SourceMapping? {
        if (sourceId.isBlank()) return null
        return SourceMapping(
            provider = MusicProvider.YOUTUBE_MUSIC,
            sourceId = sourceId,
            title = sourceId,
        )
    }

    override suspend fun getAvailability(mapping: SourceMapping): SourceAvailability =
        SourceAvailability(
            mappingKey = mapping.key,
            state = if (mapping.sourceId.isNotBlank()) AvailabilityState.AVAILABLE else AvailabilityState.UNAVAILABLE,
            checkedAtMs = nowMs(),
        )
}
