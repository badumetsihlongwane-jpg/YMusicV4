package io.ymusic.sonora.music

import io.ymusic.dynamicengine.DynamicEngineManager
import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.dynamicengine.yt.YtFeedPage
import io.ymusic.dynamicengine.yt.YtSection
import io.ymusic.dynamicengine.yt.musicSearch
import io.ymusic.settings.AppSettings
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.flow
import io.ymusic.settings.put
import kmpcommon.log.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow

data class SonoraGenre(
    val id: String,
    val label: String,
    val searchQuery: String,
    val keywords: Set<String>,
)

object SonoraGenres {
    val all: List<SonoraGenre> = listOf(
        SonoraGenre(
            id = "hip_hop",
            label = "Hip-Hop",
            searchQuery = "hip hop rap top songs",
            keywords = setOf("hip hop", "hip-hop", "rap", "trap", "drill", "freestyle", "boom bap"),
        ),
        SonoraGenre(
            id = "rnb",
            label = "R&B",
            searchQuery = "r&b soul top songs",
            keywords = setOf("r&b", "rnb", "soul", "neo-soul", "slow jams"),
        ),
        SonoraGenre(
            id = "afrobeats",
            label = "Afrobeats",
            searchQuery = "afrobeats top hits songs",
            keywords = setOf("afrobeats", "afrobeat", "afropop", "afrofusion", "naija", "afro"),
        ),
        SonoraGenre(
            id = "amapiano",
            label = "Amapiano",
            searchQuery = "amapiano top songs mix",
            keywords = setOf("amapiano", "piano", "log drum", "private school piano", "kabza", "tyla"),
        ),
        SonoraGenre(
            id = "pop",
            label = "Pop",
            searchQuery = "pop hits new songs",
            keywords = setOf("pop", "synthpop", "dance pop", "electropop", "top 40"),
        ),
        SonoraGenre(
            id = "electronic",
            label = "Electronic",
            searchQuery = "electronic house edm songs",
            keywords = setOf("electronic", "edm", "house", "techno", "dnb", "drum and bass", "trance", "dubstep"),
        ),
        SonoraGenre(
            id = "rock",
            label = "Rock",
            searchQuery = "rock alternative top songs",
            keywords = setOf("rock", "alternative", "metal", "punk", "grunge", "classic rock"),
        ),
        SonoraGenre(
            id = "indie",
            label = "Indie",
            searchQuery = "indie pop rock essentials",
            keywords = setOf("indie", "bedroom pop", "dream pop", "shoegaze", "alt"),
        ),
        SonoraGenre(
            id = "lofi",
            label = "Lo-Fi",
            searchQuery = "lofi chill beats music",
            keywords = setOf("lofi", "lo-fi", "chillhop", "beats to study", "study beats"),
        ),
        SonoraGenre(
            id = "jazz",
            label = "Jazz",
            searchQuery = "modern jazz smooth songs",
            keywords = setOf("jazz", "bossa", "saxophone", "swing", "bebop", "smooth jazz"),
        ),
        SonoraGenre(
            id = "latin",
            label = "Latin",
            searchQuery = "latin reggaeton top hits",
            keywords = setOf("latin", "reggaeton", "salsa", "bachata", "corridos", "urbano"),
        ),
        SonoraGenre(
            id = "kpop",
            label = "K-Pop",
            searchQuery = "kpop top songs hits",
            keywords = setOf("k-pop", "kpop", "korean pop"),
        ),
        SonoraGenre(
            id = "classical",
            label = "Classical",
            searchQuery = "classical piano orchestra essentials",
            keywords = setOf("classical", "symphony", "concerto", "orchestra", "sonata", "piano"),
        ),
        SonoraGenre(
            id = "chill",
            label = "Chill",
            searchQuery = "chill vibes relaxing music",
            keywords = setOf("chill", "relax", "ambient", "downtempo", "late night", "acoustic"),
        ),
        SonoraGenre(
            id = "workout",
            label = "Workout",
            searchQuery = "workout hype gym music",
            keywords = setOf("workout", "gym", "hype", "running", "cardio", "energy", "phonk"),
        ),
        SonoraGenre(
            id = "focus",
            label = "Focus",
            searchQuery = "deep focus instrumental music",
            keywords = setOf("focus", "instrumental", "study", "coding", "deep work", "soundtrack"),
        ),
    )

    private val byId: Map<String, SonoraGenre> = all.associateBy { it.id }

    fun find(id: String): SonoraGenre? = byId[id]
}

data class SonoraTasteProfile(
    val selectedGenreIds: Set<String> = emptySet(),
    val inferredGenreIds: Set<String> = emptySet(),
    val artistWeights: Map<String, Double> = emptyMap(),
    val topArtists: List<String> = emptyList(),
    val recentTrackIds: Set<String> = emptySet(),
) {
    val hasSignals: Boolean
        get() = selectedGenreIds.isNotEmpty() || inferredGenreIds.isNotEmpty() || artistWeights.isNotEmpty()

    val effectiveGenreIds: Set<String>
        get() = selectedGenreIds + inferredGenreIds
}

data class SonoraMixSeed(
    val query: String,
    val label: String,
    val genreId: String? = null,
)

class SonoraTasteStore(
    private val settings: SettingsStore,
) {
    val selectedGenres: StateFlow<Set<String>> = settings.flow(AppSettings.sonoraGenres)

    suspend fun toggleGenre(genreId: String) {
        if (SonoraGenres.find(genreId) == null) return
        val current = selectedGenres.value.toMutableSet()
        if (!current.add(genreId)) current.remove(genreId)
        settings.put(AppSettings.sonoraGenres, current)
    }

    suspend fun setGenres(genreIds: Set<String>) {
        val valid = genreIds.filterTo(LinkedHashSet()) { SonoraGenres.find(it) != null }
        settings.put(AppSettings.sonoraGenres, valid)
    }

    fun buildProfile(
        likedTracks: List<LikedTrack> = emptyList(),
        topYoutubeTracks: List<YtFeedItem> = emptyList(),
        localArtists: List<String> = emptyList(),
        localGenres: List<String> = emptyList(),
    ): SonoraTasteProfile {
        val artistWeights = LinkedHashMap<String, Double>()
        val artistDisplayNames = LinkedHashMap<String, String>()
        val recentTrackIds = LinkedHashSet<String>()
        val genreHits = LinkedHashMap<String, Int>()

        fun bumpArtist(rawArtist: String?, weight: Double) {
            val cleaned = cleanArtistName(rawArtist) ?: return
            val key = RecordingMatcher.normalizeArtist(cleaned)
            if (key.length < 2) return
            artistWeights[key] = (artistWeights[key] ?: 0.0) + weight
            artistDisplayNames.putIfAbsent(key, cleaned)
        }

        fun scanGenres(text: String?, weight: Int) {
            if (text.isNullOrBlank()) return
            val lower = text.lowercase()
            for (genre in SonoraGenres.all) {
                if (genre.keywords.any { kw -> lower.contains(kw) }) {
                    genreHits[genre.id] = (genreHits[genre.id] ?: 0) + weight
                }
            }
        }

        likedTracks.forEachIndexed { idx, track ->
            val recencyBoost = (1.0 - (idx.coerceAtMost(25) * 0.02)).coerceAtLeast(0.4)
            bumpArtist(track.artist, 4.0 * recencyBoost)
            track.videoId?.let { recentTrackIds += it }
            scanGenres("${track.title} ${track.artist.orEmpty()} ${track.album.orEmpty()}", 2)
        }

        topYoutubeTracks.forEachIndexed { idx, item ->
            val decay = (1.0 - (idx.coerceAtMost(30) * 0.025)).coerceAtLeast(0.3)
            bumpArtist(item.channelTitle ?: item.subtitleLine1, 3.0 * decay)
            if (item.id.isNotBlank()) recentTrackIds += item.id
            scanGenres("${item.title} ${item.subtitleLine1.orEmpty()} ${item.channelTitle.orEmpty()}", 1)
        }

        localArtists.take(40).forEach { artist ->
            bumpArtist(artist, 1.5)
        }
        localGenres.forEach { genreText ->
            scanGenres(genreText, 2)
        }

        val inferredGenres = genreHits.entries
            .sortedByDescending { it.value }
            .filter { it.value >= 2 }
            .take(4)
            .mapTo(LinkedHashSet()) { it.key }

        val topArtists = artistWeights.entries
            .sortedByDescending { it.value }
            .take(6)
            .mapNotNull { artistDisplayNames[it.key] }

        return SonoraTasteProfile(
            selectedGenreIds = selectedGenres.value,
            inferredGenreIds = inferredGenres,
            artistWeights = artistWeights,
            topArtists = topArtists,
            recentTrackIds = recentTrackIds,
        )
    }

    private fun cleanArtistName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val primary = raw.substringBefore("·").substringBefore("•").trim()
        val stripped = primary
            .removeSuffix(" - Topic")
            .removeSuffix(" VEVO")
            .removeSuffix("VEVO")
            .trim()
        if (stripped.length < 2) return null
        if (stripped.equals("unknown", ignoreCase = true) || stripped.equals("various artists", ignoreCase = true)) {
            return null
        }
        return stripped
    }
}

object SonoraRecommender {

    fun scoreFeedItem(item: YtFeedItem, profile: SonoraTasteProfile): Double {
        var score = 0.0

        val artistCandidate = item.channelTitle ?: item.subtitleLine1?.substringBefore("·")?.trim()
        val normalizedArtist = artistCandidate?.let { RecordingMatcher.normalizeArtist(it) }.orEmpty()
        val haystack = buildString {
            append(item.title)
            append(' ')
            append(item.subtitleLine1.orEmpty())
            append(' ')
            append(item.channelTitle.orEmpty())
        }.lowercase()

        if (normalizedArtist.isNotEmpty()) {
            val directWeight = profile.artistWeights[normalizedArtist]
            if (directWeight != null) {
                score += directWeight.coerceAtMost(12.0) * 1.8
            } else {
                val matched = profile.artistWeights.entries.firstOrNull { (k, _) ->
                    k.length >= 3 && (normalizedArtist.contains(k) || haystack.contains(k))
                }
                if (matched != null) score += matched.value.coerceAtMost(10.0) * 1.2
            }
        }

        for (genreId in profile.selectedGenreIds) {
            val genre = SonoraGenres.find(genreId) ?: continue
            if (genre.keywords.any { kw -> haystack.contains(kw) }) {
                score += 6.5
            }
        }

        for (genreId in profile.inferredGenreIds) {
            if (genreId in profile.selectedGenreIds) continue
            val genre = SonoraGenres.find(genreId) ?: continue
            if (genre.keywords.any { kw -> haystack.contains(kw) }) {
                score += 3.0
            }
        }

        if (item.musicVideo) score += 2.0
        if (item.kind == YtFeedItem.KIND_VIDEO) score += 1.0
        if (item.id.isNotBlank() && item.id !in profile.recentTrackIds) {
            // Prefer fresh discoveries slightly over tracks already in immediate history.
            score += 0.75
        }
        return score
    }

    /**
     * Re-ranks a YouTube Music Home page using the user's [profile] so matching artists & genres
     * rise above generic regional suggestions, and removes duplicate tracks across shelves.
     */
    fun personalizeFeedPage(page: YtFeedPage, profile: SonoraTasteProfile): YtFeedPage {
        if (!profile.hasSignals || page.sections.isEmpty()) return page

        val seenVideoIds = LinkedHashSet<String>()
        val scoredSections = page.sections.mapIndexed { originalIndex, section ->
            val deduped = section.items.filter { item ->
                if (item.kind != YtFeedItem.KIND_VIDEO || item.id.isBlank()) true
                else seenVideoIds.add(item.id)
            }
            val rankedItems = deduped
                .mapIndexed { idx, item -> Triple(item, scoreFeedItem(item, profile), idx) }
                .sortedWith(compareByDescending<Triple<YtFeedItem, Double, Int>> { it.second }.thenBy { it.third })
                .map { it.first }

            val sectionHeaderText = section.header?.title.orEmpty().lowercase()
            val headerGenreBonus = profile.effectiveGenreIds.count { gid ->
                SonoraGenres.find(gid)?.keywords?.any { sectionHeaderText.contains(it) } == true
            } * 4.0
            val topItemScore = rankedItems.take(4).sumOf { scoreFeedItem(it, profile) } /
                rankedItems.take(4).size.coerceAtLeast(1)
            val totalSectionScore = topItemScore + headerGenreBonus - (originalIndex * 0.15)
            Triple(section.copy(items = rankedItems), totalSectionScore, originalIndex)
        }

        val reordered = scoredSections
            .filter { it.first.items.isNotEmpty() }
            .sortedWith(compareByDescending<Triple<YtSection, Double, Int>> { it.second }.thenBy { it.third })
            .map { it.first }

        return page.copy(sections = reordered)
    }

    fun buildMixQueries(
        profile: SonoraTasteProfile,
        activeGenreId: String? = null,
    ): List<SonoraMixSeed> {
        if (activeGenreId != null) {
            val genre = SonoraGenres.find(activeGenreId) ?: return emptyList()
            val seeds = mutableListOf(
                SonoraMixSeed(query = genre.searchQuery, label = genre.label, genreId = genre.id),
                SonoraMixSeed(query = "${genre.label} new music mix", label = genre.label, genreId = genre.id),
            )
            profile.topArtists.firstOrNull()?.let { artist ->
                seeds += SonoraMixSeed(
                    query = "$artist ${genre.label} songs",
                    label = genre.label,
                    genreId = genre.id,
                )
            }
            return seeds
        }

        val seeds = mutableListOf<SonoraMixSeed>()
        profile.topArtists.take(2).forEach { artist ->
            seeds += SonoraMixSeed(query = "$artist songs mix", label = artist)
        }
        val genrePriority = (profile.selectedGenreIds.toList() + profile.inferredGenreIds.toList()).distinct()
        genrePriority.take(3 - seeds.size.coerceAtMost(2)).forEach { gid ->
            SonoraGenres.find(gid)?.let { genre ->
                seeds += SonoraMixSeed(query = genre.searchQuery, label = genre.label, genreId = genre.id)
            }
        }
        return seeds.distinctBy { it.query.lowercase() }.take(3)
    }

    suspend fun fetchPersonalizedMix(
        engines: DynamicEngineManager,
        profile: SonoraTasteProfile,
        activeGenreId: String? = null,
        limit: Int = 18,
        logger: Logger? = null,
    ): List<YtFeedItem> {
        val seeds = buildMixQueries(profile, activeGenreId)
        if (seeds.isEmpty()) return emptyList()

        val collected = coroutineScope {
            seeds.map { seed ->
                async {
                    try {
                        engines.musicSearch(query = seed.query, logger = logger)
                            .sections
                            .flatMap { it.items }
                            .filter { it.kind == YtFeedItem.KIND_VIDEO && it.id.isNotBlank() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger?.log(Logger.Level.WARN, "personalized mix query failed", e)
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        val deduped = LinkedHashMap<String, YtFeedItem>()
        for (item in collected) {
            deduped.putIfAbsent(item.id, item)
        }

        val boostProfile = if (activeGenreId != null) {
            profile.copy(selectedGenreIds = profile.selectedGenreIds + activeGenreId)
        } else {
            profile
        }

        return deduped.values
            .mapIndexed { idx, item -> Triple(item, scoreFeedItem(item, boostProfile), idx) }
            .sortedWith(compareByDescending<Triple<YtFeedItem, Double, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
            .take(limit)
    }
}
