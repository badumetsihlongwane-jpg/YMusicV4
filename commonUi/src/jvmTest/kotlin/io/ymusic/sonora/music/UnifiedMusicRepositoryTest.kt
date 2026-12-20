package io.ymusic.sonora.music

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class UnifiedMusicRepositoryTest {

    private class FakeSource(
        override val provider: MusicProvider,
        private val results: MusicSearchResults? = null,
        private val throwOnSearch: Boolean = false,
    ) : MusicSource {
        override suspend fun search(query: String, limit: Int): MusicSearchResults {
            if (throwOnSearch) throw IllegalStateException("provider down")
            return results ?: MusicSearchResults(query = query)
        }

        override suspend fun resolve(sourceId: String): SourceMapping? = null

        override suspend fun getAvailability(mapping: SourceMapping): SourceAvailability =
            SourceAvailability(mapping.key, AvailabilityState.AVAILABLE, 0L)
    }

    @Test
    fun merges_matching_tracks_across_sources_and_survives_single_source_failure() = runTest {
        val localTrack = Track(
            id = RecordingMatcher.canonicalIdFor("Horizon", "Nova", 200_000L),
            title = "Horizon",
            artist = "Nova",
            durationMs = 200_000L,
            sources = listOf(SourceMapping(MusicProvider.LOCAL, "file:///horizon.mp3", uri = "file:///horizon.mp3", title = "Horizon")),
        )
        val remoteTrack = Track(
            id = RecordingMatcher.canonicalIdFor("Horizon (Official Audio)", "Nova - Topic", 201_000L),
            title = "Horizon (Official Audio)",
            artist = "Nova - Topic",
            durationMs = 201_000L,
            sources = listOf(SourceMapping(MusicProvider.YOUTUBE_MUSIC, "vid_horizon", title = "Horizon")),
        )
        val repo = UnifiedMusicRepository(
            sources = listOf(
                FakeSource(MusicProvider.LOCAL, MusicSearchResults("horizon", tracks = listOf(localTrack))),
                FakeSource(MusicProvider.YOUTUBE_MUSIC, MusicSearchResults("horizon", tracks = listOf(remoteTrack))),
                FakeSource(MusicProvider.YOUTUBE, throwOnSearch = true),
            ),
        )

        val results = repo.searchAll("horizon")
        assertEquals(1, results.tracks.size)
        val merged = results.tracks.single()
        assertEquals(2, merged.sources.size)
        assertNotNull(repo.getTrack(merged.id))
    }
}
