package io.ymusic.sonora.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingMatcherTest {

    @Test
    fun canonical_id_matches_across_official_video_decorations_and_topic_channels() {
        val localId = RecordingMatcher.canonicalIdFor(
            title = "Midnight City",
            artist = "M83",
            durationMs = 243_000L,
        )
        val youtubeId = RecordingMatcher.canonicalIdFor(
            title = "Midnight City (Official Video) [HD]",
            artist = "M83 - Topic",
            durationMs = 245_000L,
        )
        assertEquals(localId, youtubeId)
    }

    @Test
    fun merge_recordings_combines_local_and_youtube_sources_under_one_canonical_track() {
        val localTrack = Track(
            id = RecordingMatcher.canonicalIdFor("Starlight", "Muse", 240_000L),
            title = "Starlight",
            artist = "Muse",
            album = "Black Holes and Revelations",
            durationMs = 240_000L,
            sources = listOf(
                SourceMapping(
                    provider = MusicProvider.LOCAL,
                    sourceId = "file:///music/starlight.flac",
                    uri = "file:///music/starlight.flac",
                    title = "Starlight",
                    artist = "Muse",
                    durationMs = 240_000L,
                ),
            ),
        )
        val ytTrack = Track(
            id = RecordingMatcher.canonicalIdFor("Starlight [Official Audio]", "Muse", 241_500L),
            title = "Starlight [Official Audio]",
            artist = "Muse",
            durationMs = 241_500L,
            sources = listOf(
                SourceMapping(
                    provider = MusicProvider.YOUTUBE_MUSIC,
                    sourceId = "Pgum6OT_VH8",
                    title = "Starlight [Official Audio]",
                    artist = "Muse",
                    durationMs = 241_500L,
                ),
            ),
        )

        val merged = RecordingMatcher.mergeRecordings(listOf(ytTrack, localTrack))
        assertEquals(1, merged.size)
        val track = merged.single()
        assertEquals(2, track.sources.size)
        assertEquals(MusicProvider.LOCAL, track.sources.first().provider)
        assertEquals("Black Holes and Revelations", track.album)
    }

    @Test
    fun distinct_durations_do_not_merge_as_same_recording() {
        val studio = Track(
            id = RecordingMatcher.canonicalIdFor("Echoes", "Pink Floyd", 210_000L),
            title = "Echoes",
            artist = "Pink Floyd",
            durationMs = 210_000L,
            sources = listOf(SourceMapping(MusicProvider.LOCAL, "a", title = "Echoes")),
        )
        val extended = Track(
            id = RecordingMatcher.canonicalIdFor("Echoes", "Pink Floyd", 300_000L),
            title = "Echoes",
            artist = "Pink Floyd",
            durationMs = 300_000L,
            sources = listOf(SourceMapping(MusicProvider.YOUTUBE_MUSIC, "b", title = "Echoes")),
        )
        assertFalse(RecordingMatcher.isSameRecording(studio, extended))
        assertTrue(RecordingMatcher.mergeRecordings(listOf(studio, extended)).size == 2)
    }
}
