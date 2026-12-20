package io.ymusic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClosedCaptionOff
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.ymusic.player.PlayableItem
import io.ymusic.player.PlaybackStatus
import io.ymusic.player.Player
import io.ymusic.player.Progress
import io.ymusic.settings.AppSettings
import io.ymusic.settings.flow
import io.ymusic.settings.put
import io.ymusic.sonora.music.LyricsPreference
import io.ymusic.sonora.music.LyricsSourceKind
import io.ymusic.sonora.music.SonoraLyricsBundle
import io.ymusic.sonora.music.SonoraLyricsParser
import io.ymusic.sonora.music.TimedLyricLine
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.captions_off
import io.ymusic.ui.resources.sonora_lyrics_auto
import io.ymusic.ui.resources.sonora_lyrics_captions
import io.ymusic.ui.resources.sonora_lyrics_captions_badge
import io.ymusic.ui.resources.sonora_lyrics_enable_captions
import io.ymusic.ui.resources.sonora_lyrics_in_sec
import io.ymusic.ui.resources.sonora_lyrics_loading
import io.ymusic.ui.resources.sonora_lyrics_lookahead_off
import io.ymusic.ui.resources.sonora_lyrics_lookahead_sec
import io.ymusic.ui.resources.sonora_lyrics_plain_badge
import io.ymusic.ui.resources.sonora_lyrics_synced_badge
import io.ymusic.ui.resources.sonora_lyrics_unavailable
import io.ymusic.ui.resources.sonora_lyrics_upcoming_title
import io.ymusic.ui.resources.sonora_now_playing_lyrics
import io.ymusic.ui.resources.sonora_switch_to_lyrics
import io.ymusic.ui.resources.sonora_switch_to_player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import kotlin.math.ceil

private const val SONORA_WAVE_BARS = 36
private const val MINI_WAVE_BARS = 4

@Composable
internal fun rememberLivePcmLevels(player: Player, barCount: Int): FloatArray {
    val status by player.status.collectAsStateWithLifecycle()
    val sampling = status.showsPause() && windowVisible()
    val levels by produceState(FloatArray(barCount), player, sampling, barCount) {
        val buf = FloatArray(barCount)
        if (!sampling) {
            var cur = value
            var n = 0
            while (isActive && n < 12 && cur.any { it > 0.012f }) {
                cur = FloatArray(cur.size) { i -> cur[i] * 0.78f }
                value = cur
                n++
                delay(33)
            }
            if (isActive && cur.any { it > 0.012f }) value = FloatArray(barCount)
            return@produceState
        }
        while (isActive) {
            val n = withContext(Dispatchers.Default) { player.pcmLevels(buf) }
            if (n > 0) {
                if (n < buf.size) buf.fill(0f, n, buf.size)
                value = buf.copyOf()
            }
            delay(33)
        }
    }
    return levels
}

/**
 * Interactive live audio waveform strip for SONORA Now Playing: renders real PCM audio bars
 * dancing to the active track with an integrated one-tap switch to Lyrics / Captions.
 */
@Composable
internal fun SonoraLiveWaveStrip(
    player: Player,
    hasLyrics: Boolean,
    previewLine: String?,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val levels = rememberLivePcmLevels(player, SONORA_WAVE_BARS)
    val accent = DesignColors.Accent
    val softAccent = DesignColors.InkStrong.copy(alpha = 0.65f)
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DesignColors.SurfaceElevated.copy(alpha = 0.85f))
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.35f), shape)
            .clickable(role = Role.Button, onClick = onOpenLyrics)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val n = levels.size.coerceAtLeast(1)
                val gap = size.width * 0.014f
                val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(2f)
                val mid = size.height * 0.5f
                val maxH = size.height * 0.94f
                val brush = Brush.horizontalGradient(listOf(accent, softAccent, accent))
                for (i in 0 until n) {
                    val level = levels[i].coerceIn(0f, 1f)
                    val h = (level * maxH).coerceAtLeast(3f)
                    drawRoundRect(
                        brush = brush,
                        topLeft = Offset(i * (barW + gap), mid - h * 0.5f),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (hasLyrics) DesignColors.Accent else DesignColors.FieldPill)
                    .clickable(role = Role.Button, onClick = onOpenLyrics)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Outlined.Lyrics,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (hasLyrics) DesignColors.OnAccent else DesignColors.InkStrong,
                )
                Text(
                    stringResource(Res.string.sonora_switch_to_lyrics),
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hasLyrics) DesignColors.OnAccent else DesignColors.InkStrong,
                    ),
                )
            }
        }
        if (!previewLine.isNullOrBlank()) {
            Text(
                previewLine,
                style = TextStyle(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = DesignColors.InkMuted,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Tiny live 4-bar equalizer overlay for the mini-player artwork when a song is playing. */
@Composable
internal fun SonoraMiniWaveBadge(
    player: Player,
    modifier: Modifier = Modifier,
) {
    val status by player.status.collectAsStateWithLifecycle()
    if (!status.showsPause()) return
    val levels = rememberLivePcmLevels(player, MINI_WAVE_BARS)
    val accent = DesignColors.Accent
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 16.dp, height = 10.dp)) {
            val n = levels.size.coerceAtLeast(1)
            val gap = 1.5.dp.toPx()
            val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1.5f)
            for (i in 0 until n) {
                val h = (levels[i].coerceIn(0.18f, 1f) * size.height).coerceAtLeast(2f)
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(i * (barW + gap), size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }
        }
    }
}

internal data class SonoraLyricsLoadState(
    val loading: Boolean = false,
    val bundle: SonoraLyricsBundle = SonoraLyricsBundle(),
)

@Composable
internal fun rememberSonoraLyricsState(
    graph: AppGraph,
    current: PlayableItem?,
    preferredLanguage: String?,
): SonoraLyricsLoadState {
    var state by remember(current, preferredLanguage) {
        mutableStateOf(SonoraLyricsLoadState(loading = current != null))
    }
    LaunchedEffect(current, preferredLanguage) {
        if (current == null) {
            state = SonoraLyricsLoadState(loading = false)
            return@LaunchedEffect
        }
        state = SonoraLyricsLoadState(loading = true)
        val bundle = graph.lyricsRepository.load(current, preferredLanguageCode = preferredLanguage)
        state = SonoraLyricsLoadState(loading = false, bundle = bundle)
    }
    return state
}

private val LookaheadStepsSec = listOf(10, 15, 5, 0)

@Composable
internal fun SonoraLyricsPaneView(
    graph: AppGraph,
    coordinator: PlaybackCoordinator,
    current: PlayableItem?,
    progress: Progress,
    status: PlaybackStatus,
    loadState: SonoraLyricsLoadState,
    onSwitchToPlayer: () -> Unit,
) {
    val player = coordinator.player
    val scope = rememberCoroutineScope()
    val liveLines by player.captionLines.collectAsStateWithLifecycle()
    val captions by player.captions.collectAsStateWithLifecycle()
    val lookaheadSec by remember(graph) {
        graph.settings.flow(AppSettings.sonoraLyricsLookaheadSec)
    }.collectAsStateWithLifecycle()

    var preference by remember { mutableStateOf(LyricsPreference.AUTO) }
    val resolvedTrack = remember(loadState.bundle, preference) { loadState.bundle.resolve(preference) }
    val timedLines = resolvedTrack?.lines.orEmpty()
    val lookaheadMs = lookaheadSec.coerceAtLeast(0) * 1000L
    val window = remember(timedLines, progress.positionMs, lookaheadMs) {
        SonoraLyricsParser.computeLookaheadWindow(timedLines, progress.positionMs, lookaheadMs)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(window.activeIndex, resolvedTrack?.source) {
        if (window.activeIndex >= 0) {
            listState.animateScrollToItem((window.activeIndex - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Track strip + quick return to Wave/Player
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))) {
                ArtImage(current?.displayThumbnailUrl, RoundedCornerShape(8.dp)) {
                    ThumbPlaceholder(Icons.Outlined.MusicNote, 18.dp)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    current?.displayTitle.orEmpty(),
                    color = DesignColors.InkStrong,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArtistLine(current, status, TextStyle(fontSize = 12.sp, color = DesignColors.InkSecondary), Modifier)
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(DesignColors.FieldPill)
                    .clickable(role = Role.Button, onClick = onSwitchToPlayer)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(15.dp), tint = DesignColors.Accent)
                Text(
                    stringResource(Res.string.sonora_switch_to_player),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = DesignColors.InkStrong),
                )
            }
            CaptionToggle(player, graph.settings, offTint = DesignColors.InkSecondary)
        }

        // Source chips (Auto / Lyrics / Captions) + +10s Lookahead control
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LyricsControlChip(
                label = stringResource(Res.string.sonora_lyrics_auto),
                selected = preference == LyricsPreference.AUTO,
                onClick = { preference = LyricsPreference.AUTO },
            )
            LyricsControlChip(
                label = stringResource(Res.string.sonora_now_playing_lyrics),
                selected = preference == LyricsPreference.LYRICS_ONLY,
                dotColor = if (loadState.bundle.lyrics != null) DesignColors.Accent else null,
                onClick = { preference = LyricsPreference.LYRICS_ONLY },
            )
            LyricsControlChip(
                label = stringResource(Res.string.sonora_lyrics_captions),
                selected = preference == LyricsPreference.CAPTIONS_ONLY,
                dotColor = if (loadState.bundle.captions != null || captions.tracks.isNotEmpty()) DesignColors.Accent else null,
                onClick = {
                    preference = LyricsPreference.CAPTIONS_ONLY
                    if (loadState.bundle.captions == null && captions.tracks.isNotEmpty()) {
                        player.setCaptionVisible(true)
                    }
                },
            )
            val lookaheadLabel = if (lookaheadSec > 0) {
                stringResource(Res.string.sonora_lyrics_lookahead_sec, lookaheadSec)
            } else {
                stringResource(Res.string.sonora_lyrics_lookahead_off)
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (lookaheadSec > 0) DesignColors.Accent.copy(alpha = 0.16f) else DesignColors.FieldPill)
                    .border(
                        1.dp,
                        if (lookaheadSec > 0) DesignColors.Accent.copy(alpha = 0.6f) else DesignColors.OutlineSoft.copy(alpha = 0.3f),
                        RoundedCornerShape(999.dp),
                    )
                    .clickable(role = Role.Button) {
                        val nextIdx = (LookaheadStepsSec.indexOf(lookaheadSec) + 1) % LookaheadStepsSec.size
                        val next = LookaheadStepsSec[nextIdx]
                        scope.launch { graph.settings.put(AppSettings.sonoraLyricsLookaheadSec, next) }
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    Icons.Outlined.FastForward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (lookaheadSec > 0) DesignColors.Accent else DesignColors.InkSecondary,
                )
                Text(
                    lookaheadLabel,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (lookaheadSec > 0) DesignColors.Accent else DesignColors.InkSecondary,
                    ),
                )
            }
        }

        // Active source badge
        resolvedTrack?.let { track ->
            val badgeText = when (track.source) {
                LyricsSourceKind.SYNCED_LRC -> stringResource(Res.string.sonora_lyrics_synced_badge)
                LyricsSourceKind.YOUTUBE_CAPTIONS -> track.languageLabel?.let {
                    "${stringResource(Res.string.sonora_lyrics_captions_badge)} · $it"
                } ?: stringResource(Res.string.sonora_lyrics_captions_badge)
                LyricsSourceKind.PLAIN_TEXT -> stringResource(Res.string.sonora_lyrics_plain_badge)
            }
            Text(
                badgeText,
                style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = DesignColors.InkSecondary),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }

        // Pinned +10s Lookahead preview panel (gives upcoming 10s captions/lyrics ahead for reading/writing along)
        if (lookaheadSec > 0 && timedLines.isNotEmpty() && (window.activeLine != null || window.upcoming.isNotEmpty())) {
            SonoraLookaheadCard(
                lookaheadSec = lookaheadSec,
                activeLine = window.activeLine,
                upcoming = window.upcoming.take(4),
                onSeek = { player.seekTo(it) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        HorizontalDivider(color = DesignColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loadState.loading && timedLines.isEmpty() && liveLines.isEmpty() -> {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(30.dp), color = DesignColors.Accent, strokeWidth = 2.5.dp)
                        Text(
                            stringResource(Res.string.sonora_lyrics_loading),
                            color = DesignColors.InkSecondary,
                            fontSize = 13.5.sp,
                        )
                    }
                }
                timedLines.isNotEmpty() -> {
                    val upcomingIds = remember(window.upcoming) { window.upcoming.mapTo(HashSet()) { it.line.id } }
                    val upcomingStarts = remember(window.upcoming) { window.upcoming.associate { it.line.id to it.startsInMs } }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(timedLines, key = { _, line -> line.id }) { idx, line ->
                            val isActive = idx == window.activeIndex
                            val isUpcoming = line.id in upcomingIds
                            val isPast = window.activeIndex >= 0 && idx < window.activeIndex
                            val startsInMs = upcomingStarts[line.id]
                            TimedLyricRow(
                                line = line,
                                isActive = isActive,
                                isUpcoming = isUpcoming,
                                isPast = isPast,
                                startsInMs = startsInMs,
                                onClick = { player.seekTo(line.startMs) },
                            )
                        }
                    }
                }
                !resolvedTrack?.plainText.isNullOrBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                    ) {
                        Text(
                            resolvedTrack?.plainText.orEmpty(),
                            style = TextStyle(
                                fontSize = 19.sp,
                                lineHeight = 30.sp,
                                fontWeight = FontWeight.Medium,
                                color = DesignColors.Ink,
                            ),
                        )
                    }
                }
                liveLines.isNotEmpty() -> {
                    val liveLastId = liveLines.lastOrNull()?.id
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(liveLines, key = { _, it -> it.id }) { _, line ->
                            val active = line.id == liveLastId
                            Text(
                                line.text,
                                color = if (active) DesignColors.Accent else DesignColors.InkMuted,
                                fontSize = if (active) 25.sp else 19.sp,
                                lineHeight = if (active) 33.sp else 27.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                else -> {
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            if (captions.tracks.isEmpty()) Icons.Outlined.Lyrics else Icons.Outlined.ClosedCaptionOff,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = DesignColors.Accent,
                        )
                        Text(
                            stringResource(
                                if (captions.tracks.isEmpty()) Res.string.sonora_lyrics_unavailable else Res.string.captions_off,
                            ),
                            color = DesignColors.InkSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                        if (captions.tracks.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(DesignColors.Accent)
                                    .clickable(role = Role.Button) { player.setCaptionVisible(true) }
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    stringResource(Res.string.sonora_lyrics_enable_captions),
                                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DesignColors.OnAccent),
                                )
                            }
                        }
                    }
                }
            }
        }
        SeekBar(player, progress)
        TransportRow(coordinator, status.showsPause(), playSize = 54.dp)
    }
}

@Composable
private fun SonoraLookaheadCard(
    lookaheadSec: Int,
    activeLine: TimedLyricLine?,
    upcoming: List<io.ymusic.sonora.music.UpcomingLyricLine>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.Accent.copy(alpha = 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.FastForward, contentDescription = null, modifier = Modifier.size(14.dp), tint = DesignColors.Accent)
            Text(
                stringResource(Res.string.sonora_lyrics_upcoming_title, lookaheadSec),
                style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = DesignColors.Accent),
            )
        }
        activeLine?.let { now ->
            Text(
                now.text,
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DesignColors.InkStrong),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        upcoming.forEach { next ->
            val sec = ceil(next.startsInMs / 1000.0).toInt().coerceAtLeast(1)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSeek(next.line.startMs) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(Res.string.sonora_lyrics_in_sec, sec),
                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = DesignColors.Accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(DesignColors.Accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    next.line.text,
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = DesignColors.Ink),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TimedLyricRow(
    line: TimedLyricLine,
    isActive: Boolean,
    isUpcoming: Boolean,
    isPast: Boolean,
    startsInMs: Long?,
    onClick: () -> Unit,
) {
    val textColor by animateColorAsState(
        when {
            isActive -> DesignColors.Accent
            isUpcoming -> DesignColors.InkStrong
            isPast -> DesignColors.InkFaint
            else -> DesignColors.InkMuted
        },
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isActive -> DesignColors.Accent.copy(alpha = 0.10f)
                    isUpcoming -> DesignColors.SurfaceElevated.copy(alpha = 0.55f)
                    else -> Color.Transparent
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            line.text,
            color = textColor,
            fontSize = when {
                isActive -> 23.sp
                isUpcoming -> 19.sp
                else -> 17.sp
            },
            lineHeight = when {
                isActive -> 31.sp
                isUpcoming -> 26.sp
                else -> 24.sp
            },
            fontWeight = when {
                isActive -> FontWeight.Bold
                isUpcoming -> FontWeight.SemiBold
                else -> FontWeight.Medium
            },
            modifier = Modifier.weight(1f),
        )
        if (isUpcoming && startsInMs != null) {
            val sec = ceil(startsInMs / 1000.0).toInt().coerceAtLeast(1)
            Text(
                stringResource(Res.string.sonora_lyrics_in_sec, sec),
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = DesignColors.Accent),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(DesignColors.Accent.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun LyricsControlChip(
    label: String,
    selected: Boolean,
    dotColor: Color? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) DesignColors.Accent else DesignColors.FieldPill)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dotColor != null && !selected) {
            Spacer(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        }
        Text(
            label,
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) DesignColors.OnAccent else DesignColors.Ink,
            ),
        )
    }
}
