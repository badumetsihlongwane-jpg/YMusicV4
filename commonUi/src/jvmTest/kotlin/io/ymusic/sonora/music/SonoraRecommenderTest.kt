package io.ymusic.sonora.music

import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.dynamicengine.yt.YtFeedPage
import io.ymusic.dynamicengine.yt.YtSection
import io.ymusic.dynamicengine.yt.YtSectionHeader
import io.ymusic.settings.InMemorySettingsStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SonoraRecommenderTest {

    @Test
    fun tasteStore_persists_genres_and_extracts_top_artists() = runTest {
        val store = SonoraTasteStore(InMemorySettingsStore())
        store.toggleGenre("amapiano")
        store.toggleGenre("afrobeats")
        assertEquals(setOf("amapiano", "afrobeats"), store.selectedGenres.value)

        val liked = listOf(
            LikedTrack(canonicalId = "1", title = "Water", artist = "Tyla", videoId = "vid1"),
            LikedTrack(canonicalId = "2", title = "Jump", artist = "Tyla", videoId = "vid2"),
            LikedTrack(canonicalId = "3", title = "Last Last", artist = "Burna Boy", videoId = "vid3"),
        )
        val profile = store.buildProfile(likedTracks = liked)
        assertTrue(profile.hasSignals)
        assertEquals("Tyla", profile.topArtists.first())
        assertTrue("amapiano" in profile.selectedGenreIds)
        assertTrue("vid1" in profile.recentTrackIds)
    }

    @Test
    fun personalizeFeedPage_promotes_matching_artist_and_genre_and_deduplicates() {
        val profile = SonoraTasteProfile(
            selectedGenreIds = setOf("amapiano"),
            artistWeights = mapOf("tyla" to 8.0),
            topArtists = listOf("Tyla"),
        )

        val genericTrack = YtFeedItem(kind = YtFeedItem.KIND_VIDEO, id = "g1", title = "Random Generic Pop", channelTitle = "Other")
        val preferredTrack = YtFeedItem(kind = YtFeedItem.KIND_VIDEO, id = "p1", title = "Amapiano Groove", channelTitle = "Tyla")
        val duplicateTrack = YtFeedItem(kind = YtFeedItem.KIND_VIDEO, id = "p1", title = "Amapiano Groove", channelTitle = "Tyla")

        val page = YtFeedPage(
            sections = listOf(
                YtSection(
                    header = YtSectionHeader(title = "Trending"),
                    items = listOf(genericTrack),
                ),
                YtSection(
                    header = YtSectionHeader(title = "Amapiano Essentials"),
                    items = listOf(genericTrack.copy(id = "g2"), preferredTrack),
                ),
                YtSection(
                    header = YtSectionHeader(title = "More"),
                    items = listOf(duplicateTrack),
                ),
            ),
        )

        val personalized = SonoraRecommender.personalizeFeedPage(page, profile)
        assertEquals("Amapiano Essentials", personalized.sections.first().header?.title)
        assertEquals("p1", personalized.sections.first().items.first().id)
        val allIds = personalized.sections.flatMap { it.items }.map { it.id }
        assertEquals(1, allIds.count { it == "p1" }, "duplicate video IDs across shelves must be removed")
    }

    @Test
    fun buildMixQueries_uses_active_genre_or_personal_profile() {
        val profile = SonoraTasteProfile(
            selectedGenreIds = setOf("lofi", "rnb"),
            topArtists = listOf("SZA"),
        )
        val personalSeeds = SonoraRecommender.buildMixQueries(profile)
        assertTrue(personalSeeds.any { it.query.contains("SZA") })
        assertTrue(personalSeeds.any { it.genreId == "lofi" || it.genreId == "rnb" })

        val genreSeeds = SonoraRecommender.buildMixQueries(profile, activeGenreId = "amapiano")
        assertTrue(genreSeeds.all { it.genreId == "amapiano" })
        assertTrue(genreSeeds.any { it.query.contains("amapiano", ignoreCase = true) })
    }
}
