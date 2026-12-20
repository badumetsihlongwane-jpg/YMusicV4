package io.ymusic.sonora.music

import io.ymusic.player.PlayableItem
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.mapState
import kmpcommon.log.Logger
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import projectcommon.json.longOrNull
import projectcommon.json.stringOrNull
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class LikedTrack(
    val canonicalId: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    val durationText: String? = null,
    val videoId: String? = null,
    val localUri: String? = null,
    val mediaId: Long? = null,
    val channelUrl: String? = null,
    val likedAtMs: Long = 0L,
) {
    fun toPlayableItem(): PlayableItem = when {
        !localUri.isNullOrBlank() -> PlayableItem.LocalMedia(
            uri = localUri,
            mediaId = mediaId,
            title = title,
            artist = artist,
            album = album,
            thumbnailUrl = artworkUrl,
            durationMs = durationMs,
            videoId = videoId,
        )
        !videoId.isNullOrBlank() -> PlayableItem.YtMedia(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = artworkUrl,
            duration = durationText,
            durationMs = durationMs,
            channelUrl = channelUrl,
        )
        else -> PlayableItem.YtMedia(
            videoId = canonicalId,
            title = title,
            artist = artist,
            thumbnailUrl = artworkUrl,
            duration = durationText,
            durationMs = durationMs,
            channelUrl = channelUrl,
        )
    }

    companion object {
        fun fromPlayable(item: PlayableItem, likedAtMs: Long): LikedTrack {
            val domain = item.toDomainTrack()
            return when (item) {
                is PlayableItem.LocalMedia -> LikedTrack(
                    canonicalId = domain.id.value,
                    title = item.displayTitle,
                    artist = item.artist,
                    album = item.album,
                    artworkUrl = item.thumbnailUrl,
                    durationMs = item.durationMs,
                    videoId = item.videoId,
                    localUri = item.uri,
                    mediaId = item.mediaId,
                    likedAtMs = likedAtMs,
                )
                is PlayableItem.YtMedia -> LikedTrack(
                    canonicalId = domain.id.value,
                    title = item.displayTitle,
                    artist = item.artist,
                    artworkUrl = item.thumbnailUrl,
                    durationMs = item.durationMs,
                    durationText = item.duration,
                    videoId = item.videoId,
                    channelUrl = item.channelUrl,
                    likedAtMs = likedAtMs,
                )
            }
        }
    }
}

/**
 * Local-first liked tracks repository backed by [SettingsStore], requiring no account or cloud backend.
 * Keeps canonical track IDs alongside both local and YouTube source references so playback survives
 * source changes and works offline.
 */
@OptIn(ExperimentalTime::class)
class SonoraLikedStore(
    private val settings: SettingsStore,
    private val logger: Logger? = null,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    val tracks: StateFlow<List<LikedTrack>> = settings.string(LIKED_TRACKS_KEY, "").mapState { decodeTracks(it, logger) }

    fun isLiked(item: PlayableItem): Boolean {
        val list = tracks.value
        val canonical = item.toDomainTrack().id.value
        val vid = item.videoId
        val localUri = (item as? PlayableItem.LocalMedia)?.uri
        return list.any { entry ->
            entry.canonicalId == canonical ||
                (vid != null && entry.videoId == vid) ||
                (localUri != null && entry.localUri == localUri)
        }
    }

    suspend fun toggle(item: PlayableItem): Boolean {
        val current = tracks.value
        val candidate = LikedTrack.fromPlayable(item, nowMs())
        val existingIndex = current.indexOfFirst { entry ->
            entry.canonicalId == candidate.canonicalId ||
                (candidate.videoId != null && entry.videoId == candidate.videoId) ||
                (candidate.localUri != null && entry.localUri == candidate.localUri)
        }
        val updated = if (existingIndex >= 0) {
            current.toMutableList().apply { removeAt(existingIndex) }
        } else {
            listOf(candidate) + current
        }
        settings.putString(LIKED_TRACKS_KEY, encodeTracks(updated))
        return existingIndex < 0
    }

    suspend fun remove(canonicalId: String) {
        val updated = tracks.value.filterNot { it.canonicalId == canonicalId }
        settings.putString(LIKED_TRACKS_KEY, encodeTracks(updated))
    }

    companion object {
        private const val LIKED_TRACKS_KEY = "sonora.liked_tracks.v1"

        private fun encodeTracks(tracks: List<LikedTrack>): String = buildJsonArray {
            for (t in tracks) {
                add(
                    buildJsonObject {
                        put("id", t.canonicalId)
                        put("title", t.title)
                        t.artist?.let { put("artist", it) }
                        t.album?.let { put("album", it) }
                        t.artworkUrl?.let { put("art", it) }
                        t.durationMs?.let { put("durMs", it) }
                        t.durationText?.let { put("dur", it) }
                        t.videoId?.let { put("vid", it) }
                        t.localUri?.let { put("uri", it) }
                        t.mediaId?.let { put("mid", it) }
                        t.channelUrl?.let { put("ch", it) }
                        put("ts", t.likedAtMs)
                    },
                )
            }
        }.toString()

        private fun decodeTracks(raw: String, logger: Logger?): List<LikedTrack> {
            if (raw.isBlank()) return emptyList()
            val array = try {
                Json.parseToJsonElement(raw).jsonArray
            } catch (error: Exception) {
                logger?.log(Logger.Level.WARN, "liked tracks decode failed", error)
                return emptyList()
            }
            return parseArray(array, logger)
        }

        private fun parseArray(array: JsonArray, logger: Logger?): List<LikedTrack> = array.mapNotNull { element ->
            val obj = try {
                element.jsonObject
            } catch (error: Exception) {
                logger?.log(Logger.Level.WARN, "liked track entry malformed", error)
                return@mapNotNull null
            }
            val id = obj.stringOrNull("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj.stringOrNull("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LikedTrack(
                canonicalId = id,
                title = title,
                artist = obj.stringOrNull("artist"),
                album = obj.stringOrNull("album"),
                artworkUrl = obj.stringOrNull("art"),
                durationMs = obj.longOrNull("durMs"),
                durationText = obj.stringOrNull("dur"),
                videoId = obj.stringOrNull("vid"),
                localUri = obj.stringOrNull("uri"),
                mediaId = obj.longOrNull("mid"),
                channelUrl = obj.stringOrNull("ch"),
                likedAtMs = obj.longOrNull("ts") ?: 0L,
            )
        }
    }
}

/**
 * Stores user-authored descriptions for local playlists without modifying the `:media-store` SQL schema.
 */
class SonoraPlaylistMetadataStore(
    private val settings: SettingsStore,
    private val logger: Logger? = null,
) {
    val descriptions: StateFlow<Map<Long, String>> = settings.string(PLAYLIST_DESCRIPTIONS_KEY, "").mapState { decode(it, logger) }

    fun descriptionOf(playlistId: Long): String = descriptions.value[playlistId].orEmpty()

    suspend fun setDescription(playlistId: Long, description: String) {
        val trimmed = description.trim()
        val updated = descriptions.value.toMutableMap()
        if (trimmed.isEmpty()) updated.remove(playlistId) else updated[playlistId] = trimmed
        settings.putString(PLAYLIST_DESCRIPTIONS_KEY, encode(updated))
    }

    suspend fun remove(playlistId: Long) {
        val current = descriptions.value
        if (playlistId !in current) return
        settings.putString(PLAYLIST_DESCRIPTIONS_KEY, encode(current - playlistId))
    }

    companion object {
        private const val PLAYLIST_DESCRIPTIONS_KEY = "sonora.playlist_descriptions.v1"

        private fun encode(map: Map<Long, String>): String = buildJsonObject {
            for ((id, desc) in map) {
                put(id.toString(), desc)
            }
        }.toString()

        private fun decode(raw: String, logger: Logger?): Map<Long, String> {
            if (raw.isBlank()) return emptyMap()
            val obj = try {
                Json.parseToJsonElement(raw).jsonObject
            } catch (error: Exception) {
                logger?.log(Logger.Level.WARN, "playlist descriptions decode failed", error)
                return emptyMap()
            }
            val out = LinkedHashMap<Long, String>()
            for ((key, _) in obj) {
                val id = key.toLongOrNull() ?: continue
                val value = obj.stringOrNull(key)?.takeIf { it.isNotBlank() } ?: continue
                out[id] = value
            }
            return out
        }
    }
}
