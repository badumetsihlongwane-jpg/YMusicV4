package io.ymusic.sonora.music

import io.ymusic.player.PlayableItem
import io.ymusic.player.PlayerError
import io.ymusic.ui.StubPlayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceResolverTest {

    private val localSource = SourceMapping(
        provider = MusicProvider.LOCAL,
        sourceId = "file:///music/track.m4a",
        uri = "file:///music/track.m4a",
        title = "Signal",
        artist = "Sonora",
    )
    private val ytMusicSource = SourceMapping(
        provider = MusicProvider.YOUTUBE_MUSIC,
        sourceId = "ytm_12345",
        title = "Signal",
        artist = "Sonora",
    )
    private val track = Track(
        id = RecordingMatcher.canonicalIdFor("Signal", "Sonora", 180_000L),
        title = "Signal",
        artist = "Sonora",
        durationMs = 180_000L,
        sources = listOf(ytMusicSource, localSource),
    )

    @Test
    fun prefers_local_source_when_healthy_and_falls_back_on_error() {
        var now = 1_000L
        val resolver = SourceResolver(preferLocal = true, failureCooldownMs = 60_000L, nowMs = { now })

        val best = resolver.selectBestSource(track)
        assertEquals(MusicProvider.LOCAL, best?.provider)

        val fallback = resolver.selectFallbackSource(track, localSource, PlayerError.FILE_MISSING)
        assertEquals(MusicProvider.YOUTUBE_MUSIC, fallback?.provider)

        // While local is in cooldown, YouTube Music stays selected.
        assertEquals(MusicProvider.YOUTUBE_MUSIC, resolver.selectBestSource(track)?.provider)

        // After cooldown elapses, local becomes eligible again.
        now += 61_000L
        assertEquals(MusicProvider.LOCAL, resolver.selectBestSource(track)?.provider)
    }

    @Test
    fun offline_mode_restricts_selection_to_local_mappings() {
        val remoteOnly = track.copy(sources = listOf(ytMusicSource))
        val resolver = SourceResolver()
        assertNull(resolver.selectBestSource(remoteOnly, offlineOnly = true))
        assertEquals(MusicProvider.LOCAL, resolver.selectBestSource(track, offlineOnly = true)?.provider)
    }

    @Test
    fun playback_controller_recovers_queue_item_via_fallback_source() {
        val player = StubPlayer()
        val resolver = SourceResolver(preferLocal = true)
        val controller = SonoraPlaybackController(player, resolver)

        controller.playQueue(listOf(track), startIndex = 0)
        val initialQueue = player.lastQueue
        assertNotNull(initialQueue)
        assertTrue(initialQueue.single() is PlayableItem.LocalMedia)

        player.queueState.value = player.queueState.value.copy(items = initialQueue, currentIndex = 0, queueId = "q-1")
        val recovered = controller.recoverFromPlaybackError(PlayerError(code = PlayerError.FILE_MISSING, message = "missing"))
        assertTrue(recovered)
        val updatedQueue = player.lastQueue
        assertNotNull(updatedQueue)
        assertTrue(updatedQueue.single() is PlayableItem.YtMedia)
    }
}
