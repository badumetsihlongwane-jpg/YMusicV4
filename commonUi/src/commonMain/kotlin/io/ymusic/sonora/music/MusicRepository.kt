package io.ymusic.sonora.music

import io.ymusic.mediastore.BetterMediaStore
import io.ymusic.ui.localArtUrl
import kmpcommon.log.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface MusicRepository {
    suspend fun searchTracks(query: String): List<Track>

    suspend fun searchAll(query: String): MusicSearchResults

    suspend fun getTrack(id: CanonicalTrackId): Track?

    suspend fun getAlbums(): List<Album>

    suspend fun getArtists(): List<Artist>
}

class UnifiedMusicRepository(
    private val sources: List<MusicSource>,
    private val mediaStore: BetterMediaStore? = null,
    private val logger: Logger? = null,
) : MusicRepository {
    private val indexMutex = Mutex()
    private val trackIndex = LinkedHashMap<CanonicalTrackId, Track>()

    override suspend fun searchTracks(query: String): List<Track> = searchAll(query).tracks

    override suspend fun searchAll(query: String): MusicSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MusicSearchResults(query = query)
        val perSource = coroutineScope {
            sources.map { source ->
                async {
                    try {
                        source.search(trimmed)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        logger?.log(Logger.Level.WARN, "music source search failed (${source.provider})", error)
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val mergedTracks = RecordingMatcher.mergeRecordings(perSource.flatMap { it.tracks })
        indexTracks(mergedTracks)

        val albums = perSource.flatMap { it.albums }.distinctBy { "${it.provider.name}:${it.id}" }
        val artists = perSource.flatMap { it.artists }.distinctBy { "${it.provider.name}:${it.id}" }
        val playlists = perSource.flatMap { it.playlists }.distinctBy { "${it.provider.name}:${it.id}" }

        return MusicSearchResults(
            query = trimmed,
            tracks = mergedTracks,
            albums = albums,
            artists = artists,
            playlists = playlists,
        )
    }

    override suspend fun getTrack(id: CanonicalTrackId): Track? {
        indexMutex.withLock { trackIndex[id] }?.let { return it }
        val localItems = mediaStore?.allItems().orEmpty()
        val localTracks = RecordingMatcher.mergeRecordings(localItems.map { it.toDomainTrack() })
        indexTracks(localTracks)
        return indexMutex.withLock { trackIndex[id] }
    }

    override suspend fun getAlbums(): List<Album> {
        val items = mediaStore?.allItems().orEmpty()
        return items
            .filter { !it.album.isNullOrBlank() }
            .groupBy { it.album.orEmpty() }
            .map { (albumTitle, songs) ->
                Album(
                    id = "local:album:$albumTitle",
                    title = albumTitle,
                    artist = songs.firstNotNullOfOrNull { it.artist },
                    artworkUrl = songs.firstNotNullOfOrNull { localArtUrl(it) },
                    year = songs.firstNotNullOfOrNull { it.year },
                    trackCount = songs.size,
                    provider = MusicProvider.LOCAL,
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    override suspend fun getArtists(): List<Artist> {
        val items = mediaStore?.allItems().orEmpty()
        return items
            .filter { !it.artist.isNullOrBlank() }
            .groupBy { it.artist.orEmpty() }
            .map { (artistName, songs) ->
                Artist(
                    id = "local:artist:$artistName",
                    name = artistName,
                    artworkUrl = songs.firstNotNullOfOrNull { localArtUrl(it) },
                    provider = MusicProvider.LOCAL,
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun indexTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        indexMutex.withLock {
            for (track in tracks) {
                val existing = trackIndex[track.id]
                trackIndex[track.id] = existing?.mergedWith(track) ?: track
            }
        }
    }
}
