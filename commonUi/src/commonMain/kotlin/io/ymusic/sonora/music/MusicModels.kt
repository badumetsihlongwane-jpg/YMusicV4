package io.ymusic.sonora.music

import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.mediastore.model.MediaStoreItem
import io.ymusic.player.PlayableItem
import io.ymusic.ui.largestThumbUrl
import io.ymusic.ui.localArtUrl
import kotlin.math.abs

data class CanonicalTrackId(val value: String) {
    init {
        require(value.isNotBlank()) { "CanonicalTrackId must not be blank" }
    }

    override fun toString(): String = value
}

enum class MusicProvider(val defaultPriority: Int) {
    LOCAL(100),
    YOUTUBE_MUSIC(60),
    YOUTUBE(40),
}

data class SourceMapping(
    val provider: MusicProvider,
    val sourceId: String,
    val uri: String? = null,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    val durationText: String? = null,
    val artworkUrl: String? = null,
    val channelUrl: String? = null,
    val mediaId: Long? = null,
    val loudnessGainDb: Double? = null,
    val isLive: Boolean = false,
    val priority: Int = provider.defaultPriority,
) {
    val key: String get() = "${provider.name}:$sourceId"

    fun toPlayableItem(): PlayableItem = when (provider) {
        MusicProvider.LOCAL -> PlayableItem.LocalMedia(
            uri = uri ?: sourceId,
            mediaId = mediaId,
            title = title,
            artist = artist,
            album = album,
            thumbnailUrl = artworkUrl,
            durationMs = durationMs,
            loudnessGainDb = loudnessGainDb,
            videoId = null,
        )
        MusicProvider.YOUTUBE_MUSIC, MusicProvider.YOUTUBE -> PlayableItem.YtMedia(
            videoId = sourceId,
            title = title,
            artist = artist,
            thumbnailUrl = artworkUrl,
            duration = durationText,
            durationMs = durationMs,
            live = isLive,
            channelUrl = channelUrl,
        )
    }
}

enum class AvailabilityState {
    AVAILABLE,
    OFFLINE_ONLY,
    UNAVAILABLE,
    REQUIRES_SIGN_IN,
    UNKNOWN,
}

data class SourceAvailability(
    val mappingKey: String,
    val state: AvailabilityState,
    val checkedAtMs: Long,
    val errorCode: String? = null,
)

data class Track(
    val id: CanonicalTrackId,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
    val sources: List<SourceMapping>,
) {
    fun mergedWith(other: Track): Track {
        val mergedSources = LinkedHashMap<String, SourceMapping>()
        sources.forEach { mergedSources[it.key] = it }
        other.sources.forEach { candidate ->
            val existing = mergedSources[candidate.key]
            if (existing == null || candidate.priority > existing.priority) {
                mergedSources[candidate.key] = candidate
            }
        }
        return Track(
            id = id,
            title = title.ifBlank { other.title },
            artist = artist?.takeIf { it.isNotBlank() } ?: other.artist,
            album = album?.takeIf { it.isNotBlank() } ?: other.album,
            durationMs = durationMs ?: other.durationMs,
            artworkUrl = artworkUrl ?: other.artworkUrl,
            sources = mergedSources.values.sortedByDescending { it.priority },
        )
    }
}

data class Album(
    val id: String,
    val title: String,
    val artist: String? = null,
    val artworkUrl: String? = null,
    val year: Int? = null,
    val trackCount: Int? = null,
    val url: String? = null,
    val provider: MusicProvider,
)

data class Artist(
    val id: String,
    val name: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val url: String? = null,
    val provider: MusicProvider,
)

data class MusicPlaylist(
    val id: String,
    val title: String,
    val description: String? = null,
    val artworkUrl: String? = null,
    val trackCount: Int? = null,
    val url: String? = null,
    val provider: MusicProvider,
)

data class MusicSearchResults(
    val query: String,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<MusicPlaylist> = emptyList(),
)

/**
 * Matches recordings across providers without depending on provider-specific IDs.
 * Strips common video/audio release suffixes and compares normalized title, primary artist,
 * and duration tolerance so local files and remote streams share one [CanonicalTrackId].
 */
object RecordingMatcher {
    private const val DURATION_TOLERANCE_MS = 7_500L
    private val BRACKETED_DECORATION = Regex(
        """[\(\[](official[^\)\]]*|lyric[^\)\]]*|audio[^\)\]]*|video[^\)\]]*|music video[^\)\]]*|hd|4k|hq|visualizer[^\)\]]*|explicit|clean|remaster[^\)\]]*|live[^\)\]]*|feat\.?[^\)\]]*|ft\.?[^\)\]]*)[\)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val FEAT_TAIL = Regex("""\b(feat\.?|ft\.?|featuring)\b.*$""", RegexOption.IGNORE_CASE)
    private val TOPIC_SUFFIX = Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE)

    fun normalizeTitle(raw: String): String {
        val stripped = raw
            .replace(BRACKETED_DECORATION, " ")
            .replace(FEAT_TAIL, " ")
        return collapseAsciiTokens(stripped)
    }

    fun normalizeArtist(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val primary = raw
            .replace(TOPIC_SUFFIX, "")
            .replace(FEAT_TAIL, "")
            .substringBefore("·")
            .substringBefore(",")
            .substringBefore("&")
        return collapseAsciiTokens(primary)
    }

    fun canonicalIdFor(title: String, artist: String?, durationMs: Long?): CanonicalTrackId {
        val normTitle = normalizeTitle(title).ifEmpty { "untitled" }
        val normArtist = normalizeArtist(artist)
        val bucketSec = durationMs?.takeIf { it > 0L }?.let { (it / 10_000L) * 10L }
        val key = buildString {
            append("sonora:trk:")
            append(fnv1a64Hex("$normArtist|$normTitle"))
            if (bucketSec != null) {
                append(':')
                append(bucketSec)
            }
        }
        return CanonicalTrackId(key)
    }

    fun isSameRecording(a: Track, b: Track): Boolean {
        if (a.id == b.id) return true
        val titleA = normalizeTitle(a.title)
        val titleB = normalizeTitle(b.title)
        if (titleA.isEmpty() || titleA != titleB) return false
        val artistA = normalizeArtist(a.artist)
        val artistB = normalizeArtist(b.artist)
        if (artistA.isNotEmpty() && artistB.isNotEmpty() && artistA != artistB) return false
        val durA = a.durationMs
        val durB = b.durationMs
        if (durA != null && durB != null && durA > 0L && durB > 0L) {
            return abs(durA - durB) <= DURATION_TOLERANCE_MS
        }
        return true
    }

    fun mergeRecordings(tracks: List<Track>): List<Track> {
        val result = mutableListOf<Track>()
        for (track in tracks) {
            val matchIndex = result.indexOfFirst { isSameRecording(it, track) }
            if (matchIndex >= 0) {
                result[matchIndex] = result[matchIndex].mergedWith(track)
            } else {
                result += track
            }
        }
        return result
    }

    private fun collapseAsciiTokens(input: String): String {
        val out = StringBuilder(input.length)
        var lastWasSpace = true
        for (ch in input.lowercase()) {
            val isAsciiAlnum = (ch in 'a'..'z') || (ch in '0'..'9')
            val isNonAsciiLetter = ch.code > 127 && ch.isLetter()
            if (isAsciiAlnum || isNonAsciiLetter) {
                out.append(ch)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                out.append(' ')
                lastWasSpace = true
            }
        }
        return out.toString().trim()
    }

    private fun fnv1a64Hex(input: String): String {
        var hash = -3750763034362895579L
        for (byte in input.encodeToByteArray()) {
            hash = hash xor (byte.toLong() and 0xffL)
            hash *= 1099511628211L
        }
        return hash.toULong().toString(16).padStart(16, '0')
    }
}

fun MediaStoreItem.toDomainTrack(): Track {
    val art = localArtUrl(this)
    val mapping = SourceMapping(
        provider = MusicProvider.LOCAL,
        sourceId = uri.toString(),
        uri = uri.toString(),
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = art,
        mediaId = id,
        loudnessGainDb = loudnessGainDb,
    )
    val sources = buildList {
        add(mapping)
        val vid = youtubeVid
        if (!vid.isNullOrBlank()) {
            add(
                SourceMapping(
                    provider = MusicProvider.YOUTUBE_MUSIC,
                    sourceId = vid,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = art,
                ),
            )
        }
    }
    return Track(
        id = RecordingMatcher.canonicalIdFor(title, artist, durationMs),
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = art,
        sources = sources,
    )
}

fun YtFeedItem.toDomainTrack(provider: MusicProvider = MusicProvider.YOUTUBE_MUSIC): Track {
    val artistName = channelTitle ?: subtitleLine1?.substringBefore("·")?.trim()?.takeIf { it.isNotEmpty() }
    val art = thumbs.largestThumbUrl()
    val parsedDurationMs = parseDurationMs(duration)
    val mapping = SourceMapping(
        provider = provider,
        sourceId = id,
        title = title,
        artist = artistName,
        durationMs = parsedDurationMs,
        durationText = duration,
        artworkUrl = art,
        channelUrl = channelUrl,
        isLive = live,
    )
    return Track(
        id = RecordingMatcher.canonicalIdFor(title, artistName, parsedDurationMs),
        title = title,
        artist = artistName,
        durationMs = parsedDurationMs,
        artworkUrl = art,
        sources = listOf(mapping),
    )
}

fun PlayableItem.toDomainTrack(): Track = when (this) {
    is PlayableItem.LocalMedia -> {
        val sources = buildList {
            add(
                SourceMapping(
                    provider = MusicProvider.LOCAL,
                    sourceId = uri,
                    uri = uri,
                    title = displayTitle,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = thumbnailUrl,
                    mediaId = mediaId,
                    loudnessGainDb = loudnessGainDb,
                ),
            )
            val vid = videoId
            if (!vid.isNullOrBlank()) {
                add(
                    SourceMapping(
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        sourceId = vid,
                        title = displayTitle,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        artworkUrl = thumbnailUrl,
                    ),
                )
            }
        }
        Track(
            id = RecordingMatcher.canonicalIdFor(displayTitle, artist, durationMs),
            title = displayTitle,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = thumbnailUrl,
            sources = sources,
        )
    }
    is PlayableItem.YtMedia -> Track(
        id = RecordingMatcher.canonicalIdFor(displayTitle, artist, durationMs ?: parseDurationMs(duration)),
        title = displayTitle,
        artist = artist,
        durationMs = durationMs ?: parseDurationMs(duration),
        artworkUrl = thumbnailUrl,
        sources = listOf(
            SourceMapping(
                provider = MusicProvider.YOUTUBE_MUSIC,
                sourceId = videoId,
                title = displayTitle,
                artist = artist,
                durationMs = durationMs ?: parseDurationMs(duration),
                durationText = duration,
                artworkUrl = thumbnailUrl,
                channelUrl = channelUrl,
                isLive = live,
            ),
        ),
    )
}

internal fun parseDurationMs(text: String?): Long? {
    if (text.isNullOrBlank()) return null
    val parts = text.trim().split(':').map { it.toLongOrNull() ?: return null }
    val seconds = when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> return null
    }
    return seconds * 1_000L
}
