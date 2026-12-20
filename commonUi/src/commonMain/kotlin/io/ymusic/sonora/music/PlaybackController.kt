package io.ymusic.sonora.music

import io.ymusic.player.LoopMode
import io.ymusic.player.PlayableItem
import io.ymusic.player.PlaybackState
import io.ymusic.player.Player
import io.ymusic.player.PlayerError
import io.ymusic.player.QueueOrigin
import io.ymusic.player.isEnded
import io.ymusic.player.isPlaying
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class SonoraPlaybackState(
    val currentTrack: Track? = null,
    val activeSource: SourceMapping? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val loopMode: LoopMode = LoopMode.None,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val error: PlayerError? = null,
)

interface PlaybackController {
    fun play(track: Track)

    fun playQueue(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean? = null)

    fun pause()

    fun resume()

    fun seek(positionMs: Long)

    fun next()

    fun previous()

    fun observePlaybackState(): Flow<SonoraPlaybackState>
}

class SonoraPlaybackController(
    private val player: Player,
    private val resolver: SourceResolver = SourceResolver(),
    private val offlineOnly: () -> Boolean = { false },
) : PlaybackController {
    private val activeQueueTracks = mutableMapOf<Int, Pair<Track, SourceMapping>>()

    override fun play(track: Track) {
        playQueue(listOf(track), startIndex = 0)
    }

    override fun playQueue(tracks: List<Track>, startIndex: Int, shuffle: Boolean?) {
        val resolved = mutableListOf<Triple<Track, SourceMapping, PlayableItem>>()
        for (track in tracks) {
            val mapping = resolver.selectBestSource(track, offlineOnly = offlineOnly()) ?: continue
            resolved += Triple(track, mapping, mapping.toPlayableItem())
        }
        if (resolved.isEmpty()) return
        activeQueueTracks.clear()
        resolved.forEachIndexed { index, (track, mapping, _) ->
            activeQueueTracks[index] = track to mapping
        }
        val clampedIndex = startIndex.coerceIn(0, resolved.lastIndex)
        shuffle?.let(player::setShuffle)
        player.setQueue(
            items = resolved.map { it.third },
            playIndex = clampedIndex,
            origin = QueueOrigin.Playlist,
        )
    }

    /**
     * Attempts queue-preserving source fallback when the active item fails playback and has
     * another healthy [SourceMapping] available. Returns true if a fallback source was queued.
     */
    fun recoverFromPlaybackError(error: PlayerError): Boolean {
        val queue = player.queue.value
        val index = queue.currentIndex
        val entry = activeQueueTracks[index] ?: return false
        val (track, failedMapping) = entry
        val fallback = resolver.selectFallbackSource(track, failedMapping, error.code, offlineOnly = offlineOnly())
            ?: return false
        activeQueueTracks[index] = track to fallback
        val updatedItems = queue.items.toMutableList()
        if (index !in updatedItems.indices) return false
        updatedItems[index] = fallback.toPlayableItem()
        player.setQueue(
            items = updatedItems,
            playIndex = index,
            startPositionMs = player.progress.value.positionMs.coerceAtLeast(0L),
            queueId = queue.queueId,
            origin = queue.origin,
        )
        return true
    }

    override fun pause() {
        player.pause()
    }

    override fun resume() {
        player.play()
    }

    override fun seek(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    override fun next() {
        player.skipNext()
    }

    override fun previous() {
        player.skipPrev()
    }

    override fun observePlaybackState(): Flow<SonoraPlaybackState> =
        combine(player.status, player.progress, player.queue) { status, progress, queue ->
            val currentItem = queue.currentItem
            val tracked = activeQueueTracks[queue.currentIndex]
            val track = tracked?.first ?: currentItem?.toDomainTrack()
            val activeSource = tracked?.second ?: track?.sources?.firstOrNull()
            if (activeSource != null && status.state is PlaybackState.Prepared && status.error == null) {
                resolver.reportPlaybackSuccess(activeSource)
            }
            SonoraPlaybackState(
                currentTrack = track,
                activeSource = activeSource,
                isPlaying = status.state.isPlaying() && !status.state.isEnded(),
                isBuffering = (status.state as? PlaybackState.Prepared)?.buffering == true ||
                    (status.state as? PlaybackState.Uninitialized)?.isInitializing == true,
                positionMs = progress.positionMs,
                durationMs = progress.durationMs,
                shuffleEnabled = queue.shuffle,
                loopMode = queue.loopMode,
                queueIndex = queue.currentIndex,
                queueSize = queue.items.size,
                error = status.error,
            )
        }
}
