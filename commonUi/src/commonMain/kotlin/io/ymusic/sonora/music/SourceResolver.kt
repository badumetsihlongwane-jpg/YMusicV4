package io.ymusic.sonora.music

import io.ymusic.player.PlayerError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Tracks source availability and picks the healthiest [SourceMapping] for a canonical [Track].
 * Failed sources enter a bounded cooldown so playback can fall back cleanly to an alternate
 * source (for example, local storage ↔ YouTube Music) without looping on a broken provider.
 */
@OptIn(ExperimentalTime::class)
class SourceResolver(
    private val sources: Map<MusicProvider, MusicSource> = emptyMap(),
    private val preferLocal: Boolean = true,
    private val failureCooldownMs: Long = DEFAULT_FAILURE_COOLDOWN_MS,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutableAvailability = MutableStateFlow<Map<String, SourceAvailability>>(emptyMap())
    val availability: StateFlow<Map<String, SourceAvailability>> = mutableAvailability.asStateFlow()

    fun selectBestSource(track: Track, offlineOnly: Boolean = false): SourceMapping? {
        val candidates = rankedCandidates(track.sources, offlineOnly)
        if (candidates.isEmpty()) return null
        val now = nowMs()
        return candidates.firstOrNull { isHealthy(it, now) } ?: candidates.firstOrNull { !isHardUnavailable(it, now) }
    }

    fun selectFallbackSource(
        track: Track,
        failedSource: SourceMapping,
        errorCode: String?,
        offlineOnly: Boolean = false,
    ): SourceMapping? {
        reportPlaybackError(failedSource, errorCode)
        val remaining = track.sources.filterNot { it.key == failedSource.key }
        val candidates = rankedCandidates(remaining, offlineOnly)
        val now = nowMs()
        return candidates.firstOrNull { isHealthy(it, now) }
    }

    suspend fun probeAvailability(mapping: SourceMapping): SourceAvailability {
        val source = sources[mapping.provider]
        val probed = source?.getAvailability(mapping) ?: SourceAvailability(
            mappingKey = mapping.key,
            state = AvailabilityState.UNKNOWN,
            checkedAtMs = nowMs(),
        )
        record(probed)
        return probed
    }

    fun reportPlaybackError(mapping: SourceMapping, errorCode: String?) {
        val state = when (errorCode) {
            PlayerError.FILE_MISSING, PlayerError.FOLDER_ACCESS_LOST, PlayerError.PLAYBACK_UNAVAILABLE ->
                AvailabilityState.UNAVAILABLE
            "sign_in_required", "LOGIN_REQUIRED" -> AvailabilityState.REQUIRES_SIGN_IN
            else -> AvailabilityState.UNAVAILABLE
        }
        record(
            SourceAvailability(
                mappingKey = mapping.key,
                state = state,
                checkedAtMs = nowMs(),
                errorCode = errorCode,
            ),
        )
    }

    fun reportPlaybackSuccess(mapping: SourceMapping) {
        record(
            SourceAvailability(
                mappingKey = mapping.key,
                state = AvailabilityState.AVAILABLE,
                checkedAtMs = nowMs(),
                errorCode = null,
            ),
        )
    }

    private fun rankedCandidates(mappings: List<SourceMapping>, offlineOnly: Boolean): List<SourceMapping> =
        mappings
            .filter { !offlineOnly || it.provider == MusicProvider.LOCAL }
            .sortedWith(
                compareByDescending<SourceMapping> { if (preferLocal && it.provider == MusicProvider.LOCAL) 1 else 0 }
                    .thenByDescending { it.priority },
            )

    private fun isHealthy(mapping: SourceMapping, now: Long): Boolean {
        val status = mutableAvailability.value[mapping.key] ?: return true
        if (status.state == AvailabilityState.AVAILABLE || status.state == AvailabilityState.UNKNOWN) return true
        return now - status.checkedAtMs >= failureCooldownMs
    }

    private fun isHardUnavailable(mapping: SourceMapping, now: Long): Boolean {
        val status = mutableAvailability.value[mapping.key] ?: return false
        return status.state == AvailabilityState.UNAVAILABLE && now - status.checkedAtMs < failureCooldownMs
    }

    private fun record(entry: SourceAvailability) {
        mutableAvailability.value = mutableAvailability.value + (entry.mappingKey to entry)
    }

    companion object {
        const val DEFAULT_FAILURE_COOLDOWN_MS: Long = 5 * 60 * 1_000L
    }
}
