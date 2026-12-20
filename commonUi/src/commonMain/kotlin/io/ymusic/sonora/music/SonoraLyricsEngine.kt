package io.ymusic.sonora.music

import io.ymusic.player.PlayableItem
import io.ymusic.player.Player
import kmpcommon.log.Logger
import kmphttp.KmpHttpClient
import kmphttp.RequestBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import projectcommon.json.boolOrNull
import projectcommon.json.doubleOrNull
import projectcommon.json.objectOrNull
import projectcommon.json.objects
import projectcommon.json.stringOrNull
import kotlin.math.abs

data class TimedLyricLine(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

enum class LyricsSourceKind {
    SYNCED_LRC,
    PLAIN_TEXT,
    YOUTUBE_CAPTIONS,
}

enum class LyricsPreference {
    AUTO,
    LYRICS_ONLY,
    CAPTIONS_ONLY,
}

data class SonoraLyricsTrack(
    val source: LyricsSourceKind,
    val languageLabel: String? = null,
    val lines: List<TimedLyricLine> = emptyList(),
    val plainText: String? = null,
    val synced: Boolean = false,
) {
    val isEmpty: Boolean
        get() = lines.isEmpty() && plainText.isNullOrBlank()
}

data class UpcomingLyricLine(
    val line: TimedLyricLine,
    val startsInMs: Long,
)

data class LyricsLookaheadWindow(
    val activeIndex: Int,
    val activeLine: TimedLyricLine?,
    val upcoming: List<UpcomingLyricLine>,
)

data class RemoteCaptionTrack(
    val languageCode: String,
    val name: String,
    val baseUrl: String,
    val isDefault: Boolean = false,
    val isAsr: Boolean = false,
)

data class SonoraLyricsBundle(
    val lyrics: SonoraLyricsTrack? = null,
    val captions: SonoraLyricsTrack? = null,
    val availableCaptionLanguages: List<String> = emptyList(),
) {
    fun resolve(preference: LyricsPreference): SonoraLyricsTrack? = when (preference) {
        LyricsPreference.LYRICS_ONLY -> lyrics
        LyricsPreference.CAPTIONS_ONLY -> captions
        LyricsPreference.AUTO -> when {
            lyrics != null && lyrics.synced && !lyrics.isEmpty -> lyrics
            captions != null && !captions.isEmpty -> captions
            lyrics != null && !lyrics.isEmpty -> lyrics
            else -> null
        }
    }
}

object SonoraLyricsParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val lrcTagRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val vttTimingRegex = Regex(
        """^(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""",
    )
    private val inlineTagRegex = Regex("""<[^>]+>""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val artistTitleSplitRegex = Regex("""\s+[-–—]\s+""")

    fun extractTrackQuery(rawTitle: String, rawArtist: String?): Pair<String, String?> {
        val cleanedArtist = rawArtist
            ?.substringBefore("·")
            ?.substringBefore("•")
            ?.trim()
            ?.removeSuffix(" - Topic")
            ?.removeSuffix("VEVO")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val cleanedTitle = stripBracketedNoise(rawTitle).trim()
        val splitParts = artistTitleSplitRegex.split(cleanedTitle, limit = 2)
        if (splitParts.size == 2) {
            val left = splitParts[0].trim()
            val right = stripBracketedNoise(splitParts[1]).trim()
            if (left.length in 2..48 && right.isNotBlank()) {
                val chosenArtist = cleanedArtist?.takeIf {
                    left.equals(it, ignoreCase = true) || it.contains(left, ignoreCase = true)
                } ?: left
                return right to chosenArtist
            }
        }
        return cleanedTitle.ifBlank { rawTitle.trim() } to cleanedArtist
    }

    private fun stripBracketedNoise(raw: String): String {
        val normalized = raw
            .replace(
                Regex(
                    """[\(\[](official[^\)\]]*|lyric[^\)\]]*|audio[^\)\]]*|video[^\)\]]*|music video[^\)\]]*|hd|4k|hq|visualizer[^\)\]]*|explicit|clean|remaster[^\)\]]*|live[^\)\]]*|feat\.?[^\)\]]*|ft\.?[^\)\]]*)[\)\]]""",
                    RegexOption.IGNORE_CASE,
                ),
                " ",
            )
            .replace(Regex("""\b(?:feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), " ")
            .replace(multiSpaceRegex, " ")
            .trim()
        return normalized.ifBlank { raw.trim() }
    }

    fun parseLrc(lrc: String): List<TimedLyricLine> {
        if (lrc.isBlank()) return emptyList()
        val raw = mutableListOf<Pair<Long, String>>()
        for (rawLine in lrc.lineSequence()) {
            val matches = lrcTagRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val text = rawLine.replace(lrcTagRegex, "").trim()
            if (text.isBlank()) continue
            for (match in matches) {
                val mins = match.groupValues[1].toLongOrNull() ?: continue
                val secs = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val startMs = mins * 60_000L + secs * 1_000L + fracMs
                raw += startMs to text
            }
        }
        if (raw.isEmpty()) return emptyList()
        raw.sortBy { it.first }
        return raw.mapIndexed { idx, (startMs, text) ->
            val nextStart = raw.getOrNull(idx + 1)?.first
            val endMs = if (nextStart != null && nextStart > startMs) nextStart else startMs + 4_500L
            TimedLyricLine(id = idx, startMs = startMs, endMs = endMs, text = text)
        }
    }

    fun parseWebVtt(vtt: String): List<TimedLyricLine> {
        if (vtt.isBlank()) return emptyList()
        val lines = vtt.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val parsed = mutableListOf<TimedLyricLine>()
        var i = 0
        while (i < lines.size) {
            val timingMatch = vttTimingRegex.find(lines[i].trim())
            if (timingMatch == null) {
                i++
                continue
            }
            val startMs = vttTimeMs(
                timingMatch.groupValues[1],
                timingMatch.groupValues[2],
                timingMatch.groupValues[3],
                timingMatch.groupValues[4],
            )
            val endMs = vttTimeMs(
                timingMatch.groupValues[5],
                timingMatch.groupValues[6],
                timingMatch.groupValues[7],
                timingMatch.groupValues[8],
            ).coerceAtLeast(startMs + 500L)
            i++
            val cueLines = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                val cleaned = cleanVttText(lines[i])
                if (cleaned.isNotBlank()) cueLines += cleaned
                i++
            }
            if (cueLines.isEmpty()) continue
            val text = cueLines.joinToString("\n").trim()
            if (text.isBlank()) continue
            // YouTube auto-captions often emit rolling 2-line cues where line 1 repeats the previous cue's tail.
            val prev = parsed.lastOrNull()
            val dedupedText = if (prev != null && cueLines.size >= 2 && prev.text.endsWith(cueLines.first(), ignoreCase = true)) {
                cueLines.drop(1).joinToString("\n").trim()
            } else {
                text
            }
            if (dedupedText.isBlank()) continue
            if (prev != null && prev.text.equals(dedupedText, ignoreCase = true) && startMs - prev.startMs < 2_000L) {
                parsed[parsed.lastIndex] = prev.copy(endMs = maxOf(prev.endMs, endMs))
            } else {
                parsed += TimedLyricLine(id = parsed.size, startMs = startMs, endMs = endMs, text = dedupedText)
            }
        }
        return parsed.mapIndexed { idx, item -> item.copy(id = idx) }
    }

    private fun vttTimeMs(h: String, m: String, s: String, ms: String): Long {
        val hours = h.toLongOrNull() ?: 0L
        val mins = m.toLongOrNull() ?: 0L
        val secs = s.toLongOrNull() ?: 0L
        val millis = ms.toLongOrNull() ?: 0L
        return ((hours * 3600L) + (mins * 60L) + secs) * 1000L + millis
    }

    private fun cleanVttText(raw: String): String = raw
        .replace(inlineTagRegex, "")
        .replace("&amp;", "&")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace(multiSpaceRegex, " ")
        .trim()

    fun parseCaptionTracksFromPlayerResponse(playerResponseJson: String): List<RemoteCaptionTrack> {
        if (playerResponseJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(playerResponseJson).jsonObject }.getOrNull() ?: return emptyList()
        val flattened = root.objects("captionTracks")
        val nested = root.objectOrNull("captions")
            ?.objectOrNull("playerCaptionsTracklistRenderer")
            ?.objects("captionTracks")
            .orEmpty()
        val source = if (flattened.isNotEmpty()) flattened else nested
        return source.mapNotNull { obj ->
            val url = obj.stringOrNull("baseUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lang = obj.stringOrNull("languageCode").orEmpty()
            val name = obj.stringOrNull("name")
                ?: obj.objectOrNull("name")?.stringOrNull("simpleText")
                ?: obj.objectOrNull("name")?.objects("runs")?.firstOrNull()?.stringOrNull("text")
                ?: lang
            val isAsr = obj.boolOrNull("isAsr") ?: (obj.stringOrNull("kind") == "asr")
            val isDefault = obj.boolOrNull("isDefault") ?: false
            RemoteCaptionTrack(
                languageCode = lang,
                name = name.ifBlank { lang },
                baseUrl = url,
                isDefault = isDefault,
                isAsr = isAsr,
            )
        }
    }

    /**
     * Computes the currently active lyric/caption line at [positionMs] and all upcoming cues whose
     * start time lies within `(positionMs, positionMs + lookaheadMs]` (default 10 seconds ahead).
     */
    fun computeLookaheadWindow(
        lines: List<TimedLyricLine>,
        positionMs: Long,
        lookaheadMs: Long = 10_000L,
    ): LyricsLookaheadWindow {
        if (lines.isEmpty()) return LyricsLookaheadWindow(-1, null, emptyList())
        val pos = positionMs.coerceAtLeast(0L)
        var activeIdx = -1
        for (idx in lines.indices) {
            val line = lines[idx]
            if (pos >= line.startMs) {
                activeIdx = idx
            } else {
                break
            }
        }
        val activeLine = lines.getOrNull(activeIdx)?.takeIf { pos <= it.endMs + 1_500L }
        val resolvedActiveIdx = if (activeLine != null) activeIdx else -1

        val windowEnd = pos + lookaheadMs.coerceAtLeast(0L)
        val upcoming = if (lookaheadMs <= 0L) {
            emptyList()
        } else {
            lines.asSequence()
                .filter { it.startMs > pos && it.startMs <= windowEnd }
                .map { UpcomingLyricLine(line = it, startsInMs = it.startMs - pos) }
                .toList()
        }
        return LyricsLookaheadWindow(
            activeIndex = resolvedActiveIdx,
            activeLine = activeLine,
            upcoming = upcoming,
        )
    }
}

class SonoraLyricsRepository(
    private val httpClient: KmpHttpClient,
    private val player: Player,
    private val logger: Logger? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache = LinkedHashMap<String, SonoraLyricsBundle>()

    suspend fun load(
        item: PlayableItem,
        preferredLanguageCode: String? = null,
    ): SonoraLyricsBundle {
        val cacheKey = "${trackCacheKey(item)}|${preferredLanguageCode.orEmpty()}"
        mutex.withLock { cache[cacheKey] }?.let { return it }

        val result = withContext(Dispatchers.IO) {
            val rawArtist = when (item) {
                is PlayableItem.YtMedia -> item.artist
                is PlayableItem.LocalMedia -> item.artist
            }
            val (queryTitle, queryArtist) = SonoraLyricsParser.extractTrackQuery(
                item.displayTitle,
                rawArtist,
            )
            val durationSec = item.durationMs?.takeIf { it > 0L }?.div(1000L)

            val lyricsTrack = fetchLrclib(queryTitle, queryArtist, durationSec)
            val (captionsTrack, languages) = if (item is PlayableItem.YtMedia) {
                fetchYoutubeCaptions(item.videoId, preferredLanguageCode)
            } else {
                null to emptyList()
            }

            SonoraLyricsBundle(
                lyrics = lyricsTrack,
                captions = captionsTrack,
                availableCaptionLanguages = languages,
            )
        }

        if (result.lyrics != null || result.captions != null) {
            mutex.withLock {
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    val oldest = cache.keys.firstOrNull()
                    if (oldest != null) cache.remove(oldest)
                }
                cache[cacheKey] = result
            }
        }
        return result
    }

    private fun trackCacheKey(item: PlayableItem): String = when (item) {
        is PlayableItem.YtMedia -> "yt:${item.videoId}"
        is PlayableItem.LocalMedia -> "local:${item.uri}"
    }

    private suspend fun fetchLrclib(
        title: String,
        artist: String?,
        durationSec: Long?,
    ): SonoraLyricsTrack? {
        if (title.isBlank()) return null

        // Stage 1: Exact match via /api/get when artist is known.
        if (!artist.isNullOrBlank()) {
            val url = buildString {
                append("https://lrclib.net/api/get?track_name=")
                append(urlEncode(title))
                append("&artist_name=")
                append(urlEncode(artist))
                if (durationSec != null && durationSec > 0) {
                    append("&duration=")
                    append(durationSec)
                }
            }
            val body = httpGet(url)
            if (body != null) {
                val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                val track = parsed?.let(::lrclibObjectToTrack)
                if (track != null && !track.isEmpty) return track
            }
        }

        // Stage 2: Fuzzy search via /api/search?q=...
        val searchQuery = listOfNotNull(artist, title).joinToString(" ").trim()
        val searchUrl = "https://lrclib.net/api/search?q=${urlEncode(searchQuery)}"
        val searchBody = httpGet(searchUrl) ?: return null
        val candidates = runCatching { json.parseToJsonElement(searchBody).jsonArray }.getOrNull()
            ?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
            .orEmpty()
        if (candidates.isEmpty()) return null

        val normTitle = RecordingMatcher.normalizeTitle(title)
        val normArtist = artist?.let(RecordingMatcher::normalizeArtist).orEmpty()

        val best = candidates.maxByOrNull { obj ->
            var score = 0.0
            val synced = obj.stringOrNull("syncedLyrics")
            val plain = obj.stringOrNull("plainLyrics")
            if (!synced.isNullOrBlank()) score += 10.0 else if (!plain.isNullOrBlank()) score += 4.0 else return@maxByOrNull -100.0
            val cTitle = RecordingMatcher.normalizeTitle(obj.stringOrNull("trackName").orEmpty())
            val cArtist = RecordingMatcher.normalizeArtist(obj.stringOrNull("artistName").orEmpty())
            if (cTitle == normTitle) score += 8.0 else if (cTitle.contains(normTitle) || normTitle.contains(cTitle)) score += 4.0
            if (normArtist.isNotEmpty() && (cArtist == normArtist || cArtist.contains(normArtist) || normArtist.contains(cArtist))) {
                score += 6.0
            }
            val cDur = obj.doubleOrNull("duration")?.toLong()
            if (durationSec != null && cDur != null) {
                val delta = abs(cDur - durationSec)
                score += when {
                    delta <= 3L -> 5.0
                    delta <= 10L -> 2.0
                    delta > 45L -> -4.0
                    else -> 0.0
                }
            }
            score
        }
        return best?.let(::lrclibObjectToTrack)?.takeUnless { it.isEmpty }
    }

    private fun lrclibObjectToTrack(obj: JsonObject): SonoraLyricsTrack? {
        val syncedRaw = obj.stringOrNull("syncedLyrics")?.takeIf { it.isNotBlank() }
        val plainRaw = obj.stringOrNull("plainLyrics")?.takeIf { it.isNotBlank() }
        if (syncedRaw != null) {
            val parsed = SonoraLyricsParser.parseLrc(syncedRaw)
            if (parsed.isNotEmpty()) {
                return SonoraLyricsTrack(
                    source = LyricsSourceKind.SYNCED_LRC,
                    lines = parsed,
                    plainText = plainRaw,
                    synced = true,
                )
            }
        }
        if (plainRaw != null) {
            return SonoraLyricsTrack(
                source = LyricsSourceKind.PLAIN_TEXT,
                lines = emptyList(),
                plainText = plainRaw,
                synced = false,
            )
        }
        return null
    }

    private suspend fun fetchYoutubeCaptions(
        videoId: String,
        preferredLanguageCode: String?,
    ): Pair<SonoraLyricsTrack?, List<String>> {
        val responseJson = try {
            player.requestPlayerResponse(videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger?.log(Logger.Level.WARN, "caption playerResponse failed", e)
            null
        } ?: return null to emptyList()

        val tracks = SonoraLyricsParser.parseCaptionTracksFromPlayerResponse(responseJson)
        if (tracks.isEmpty()) return null to emptyList()
        val languages = tracks.map { it.name }.distinct()

        val selected = pickBestCaptionTrack(tracks, preferredLanguageCode) ?: return null to languages
        val vttUrl = selected.baseUrl + (if ('?' in selected.baseUrl) "&" else "?") + "fmt=vtt"
        val vttBody = httpGet(vttUrl) ?: return null to languages
        val lines = SonoraLyricsParser.parseWebVtt(vttBody)
        if (lines.isEmpty()) return null to languages

        return SonoraLyricsTrack(
            source = LyricsSourceKind.YOUTUBE_CAPTIONS,
            languageLabel = selected.name,
            lines = lines,
            plainText = lines.joinToString("\n") { it.text },
            synced = true,
        ) to languages
    }

    private fun pickBestCaptionTrack(
        tracks: List<RemoteCaptionTrack>,
        preferredLanguageCode: String?,
    ): RemoteCaptionTrack? {
        val pref = preferredLanguageCode?.lowercase()?.takeIf { it.isNotBlank() }
        if (pref != null) {
            tracks.firstOrNull { !it.isAsr && it.languageCode.lowercase().startsWith(pref) }?.let { return it }
            tracks.firstOrNull { it.languageCode.lowercase().startsWith(pref) }?.let { return it }
        }
        return tracks.firstOrNull { !it.isAsr && it.isDefault }
            ?: tracks.firstOrNull { !it.isAsr && it.languageCode.lowercase().startsWith("en") }
            ?: tracks.firstOrNull { !it.isAsr }
            ?: tracks.firstOrNull { it.languageCode.lowercase().startsWith("en") }
            ?: tracks.firstOrNull()
    }

    private suspend fun httpGet(url: String): String? = try {
        val response = httpClient.execute(
            RequestBuilder()
                .url(url)
                .header("User-Agent", "SONORA/4.0 (https://github.com/ymusic-io/YMusicV4)")
                .get()
                .build(),
        )
        try {
            if (!response.isSuccessful) null else response.body.byteString().utf8()
        } finally {
            response.close()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger?.log(Logger.Level.WARN, "lyrics HTTP fetch failed", e)
        null
    }

    private fun urlEncode(value: String): String = buildString(value.length) {
        for (byte in value.encodeToByteArray()) {
            val c = byte.toInt() and 0xFF
            when {
                c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code ||
                    c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code -> append(c.toChar())
                c == ' '.code -> append('+')
                else -> {
                    append('%')
                    append(c.toString(16).uppercase().padStart(2, '0'))
                }
            }
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 32
    }
}
