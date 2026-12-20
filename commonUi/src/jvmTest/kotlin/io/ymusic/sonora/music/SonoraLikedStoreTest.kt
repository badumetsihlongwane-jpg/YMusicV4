package io.ymusic.sonora.music

import io.ymusic.player.PlayableItem
import io.ymusic.settings.InMemorySettingsStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SonoraLikedStoreTest {

    @Test
    fun toggles_and_persists_liked_tracks_and_playlist_descriptions() = runTest {
        val settings = InMemorySettingsStore()
        val liked = SonoraLikedStore(settings, nowMs = { 42_000L })
        val item = PlayableItem.YtMedia(
            videoId = "abc123",
            title = "Pulse",
            artist = "Sonora",
            duration = "3:20",
            durationMs = 200_000L,
        )

        assertFalse(liked.isLiked(item))
        assertTrue(liked.toggle(item))
        assertTrue(liked.isLiked(item))
        assertEquals(1, liked.tracks.value.size)

        // Fresh store instance over the same SettingsStore reads the persisted entries.
        val reloaded = SonoraLikedStore(settings)
        assertTrue(reloaded.isLiked(item))
        assertFalse(reloaded.toggle(item))
        assertTrue(reloaded.tracks.value.isEmpty())

        val meta = SonoraPlaylistMetadataStore(settings)
        meta.setDescription(7L, "Late night ambient synth")
        assertEquals("Late night ambient synth", SonoraPlaylistMetadataStore(settings).descriptionOf(7L))
        meta.remove(7L)
        assertEquals("", meta.descriptionOf(7L))
    }
}
