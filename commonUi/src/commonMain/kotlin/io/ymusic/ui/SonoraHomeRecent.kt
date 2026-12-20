package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.ymusic.player.QueueOrigin
import io.ymusic.ui.playhistory.PlayAgainSession
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.error_generic
import io.ymusic.ui.resources.n_songs
import io.ymusic.ui.resources.play_again_resume
import io.ymusic.ui.resources.play_again_track_of
import io.ymusic.ui.resources.section_downloads
import io.ymusic.ui.resources.section_play_again
import io.ymusic.ui.resources.section_settings
import io.ymusic.ui.resources.sonora_greeting_afternoon
import io.ymusic.ui.resources.sonora_greeting_evening
import io.ymusic.ui.resources.sonora_greeting_morning
import io.ymusic.ui.resources.sonora_liked_songs
import io.ymusic.ui.resources.sonora_local_music
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private data class QuickTileData(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val icon: ImageVector = Icons.Outlined.MusicNote,
    val accentTile: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalTime::class)
@Composable
internal fun SonoraHomeHeader(graph: AppGraph, coordinator: PlaybackCoordinator) {
    val store = graph.playHistory?.playAgain
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val navigate = LocalNavigateToSection.current
    val genericError = stringResource(Res.string.error_generic)
    val log = remember(graph) { graph.logger?.fork("sonora-home") }
    var sessions by remember(store) { mutableStateOf<List<PlayAgainSession>>(emptyList()) }
    var localSongCount by remember(graph.mediaStore) { mutableStateOf<Int?>(null) }
    val likedTracks by graph.likedTracks.tracks.collectAsStateWithLifecycle()

    LaunchedEffect(store, genericError) {
        if (store == null) return@LaunchedEffect
        store.changes.onStart { emit(Unit) }.collectLatest {
            try {
                sessions = store.sessions()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log?.log(kmpcommon.log.Logger.Level.WARN, "recent listening failed to load", error)
                sessions = emptyList()
                snackbar(genericError)
            }
        }
    }

    LaunchedEffect(graph.mediaStore) {
        val mediaStore = graph.mediaStore ?: return@LaunchedEffect
        mediaStore.itemsChanges().onStart { emit(Unit) }.collectLatest {
            try {
                localSongCount = mediaStore.allItems().size
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log?.log(kmpcommon.log.Logger.Level.WARN, "local song count failed", error)
            }
        }
    }

    val hour = remember {
        Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
            .toLocalDateTime(TimeZone.currentSystemDefault()).hour
    }
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> Res.string.sonora_greeting_morning
            in 12..17 -> Res.string.sonora_greeting_afternoon
            else -> Res.string.sonora_greeting_evening
        },
    )

    val likedTitle = stringResource(Res.string.sonora_liked_songs)
    val likedSub = pluralStringResource(Res.plurals.n_songs, likedTracks.size, likedTracks.size)
    val localTitle = stringResource(Res.string.sonora_local_music)
    val localSub = localSongCount?.let { pluralStringResource(Res.plurals.n_songs, it, it) }

    val quickTiles = buildList {
        add(
            QuickTileData(
                id = "quick:liked",
                title = likedTitle,
                subtitle = likedSub,
                icon = Icons.Default.Favorite,
                accentTile = true,
                onClick = {
                    if (likedTracks.isNotEmpty()) {
                        coordinator.player.setQueue(
                            likedTracks.map { it.toPlayableItem() },
                            playIndex = 0,
                            origin = QueueOrigin.Playlist,
                        )
                    } else {
                        navigate(AppSection.Library)
                    }
                },
            ),
        )
        if (graph.mediaStore != null) {
            add(
                QuickTileData(
                    id = "quick:local",
                    title = localTitle,
                    subtitle = localSub,
                    icon = Icons.Outlined.LibraryMusic,
                    onClick = { navigate(AppSection.Library) },
                ),
            )
        }
        sessions.take(4).forEach { session ->
            add(
                QuickTileData(
                    id = "quick:${session.queueId}",
                    title = session.title,
                    artworkUrl = session.thumbnailUrl,
                    onClick = {
                        scope.launch {
                            try {
                                if (!coordinator.playAgain(session)) snackbar(genericError)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                log?.log(kmpcommon.log.Logger.Level.WARN, "quick resume failed", error)
                                snackbar(genericError)
                            }
                        }
                    },
                ),
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                greeting,
                style = MaterialTheme.typography.headlineMedium,
                color = DesignColors.InkStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (graph.downloads != null) {
                ActionIcon(
                    Icons.Outlined.FileDownload,
                    stringResource(Res.string.section_downloads),
                    tint = DesignColors.InkMuted,
                    onClick = { navigate(AppSection.Downloads) },
                )
            }
            ActionIcon(
                Icons.Outlined.Settings,
                stringResource(Res.string.section_settings),
                tint = DesignColors.InkMuted,
                onClick = { navigate(AppSection.Settings) },
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quickTiles.chunked(2).forEach { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowTiles.forEach { tile ->
                        QuickAccessTile(tile, Modifier.weight(1f))
                    }
                    if (rowTiles.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        val recent = sessions.take(10)
        if (recent.isNotEmpty()) {
            SonoraRecentCarousel(recent) { session ->
                scope.launch {
                    try {
                        if (!coordinator.playAgain(session)) snackbar(genericError)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        log?.log(kmpcommon.log.Logger.Level.WARN, "recent listening failed to resume", error)
                        snackbar(genericError)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SonoraHomeRecent(graph: AppGraph, coordinator: PlaybackCoordinator) {
    SonoraHomeHeader(graph, coordinator)
}

@Composable
private fun QuickAccessTile(tile: QuickTileData, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.25f), shape)
            .clickable(onClick = tile.onClick, role = Role.Button),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .then(
                    if (tile.accentTile) {
                        Modifier.background(
                            Brush.linearGradient(
                                listOf(
                                    DesignColors.Accent,
                                    DesignColors.Accent.copy(alpha = 0.65f),
                                ),
                            ),
                        )
                    } else {
                        Modifier.background(DesignColors.PlaceholderDim)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (tile.artworkUrl != null) {
                ArtImage(tile.artworkUrl, RoundedCornerShape(0.dp)) {
                    Icon(tile.icon, contentDescription = null, tint = DesignColors.PlaceholderIcon, modifier = Modifier.size(22.dp))
                }
            } else {
                Icon(
                    tile.icon,
                    contentDescription = null,
                    tint = if (tile.accentTile) DesignColors.OnAccent else DesignColors.Accent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                tile.title,
                color = DesignColors.InkStrong,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (tile.subtitle == null) 2 else 1,
                lineHeight = 16.sp,
                overflow = TextOverflow.Ellipsis,
            )
            tile.subtitle?.let { sub ->
                Text(
                    sub,
                    color = DesignColors.InkSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SonoraRecentCarousel(
    recent: List<PlayAgainSession>,
    onResume: (PlayAgainSession) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(width = 4.dp, height = 16.dp)
                    .background(DesignColors.Accent, RoundedCornerShape(2.dp)),
            )
            Text(
                stringResource(Res.string.section_play_again),
                style = MaterialTheme.typography.titleLarge,
                color = DesignColors.InkStrong,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recent, key = { it.queueId }) { session ->
                RecentListeningCard(session) { onResume(session) }
            }
        }
    }
}

@Composable
private fun RecentListeningCard(session: PlayAgainSession, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .width(150.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            ArtImage(session.thumbnailUrl, RoundedCornerShape(12.dp)) {
                ThumbPlaceholder(Icons.Outlined.MusicNote, 28.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .size(36.dp).clip(CircleShape).background(DesignColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    stringResource(Res.string.play_again_resume),
                    tint = DesignColors.OnAccent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Text(
            session.title,
            color = DesignColors.InkStrong,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(Res.string.play_again_track_of, session.queueIndex + 1, session.queueSize),
            color = DesignColors.InkSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = {
                if (session.durationMs > 0) {
                    (session.positionMs.toFloat() / session.durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
            },
            modifier = Modifier.fillMaxWidth().height(2.5.dp).clip(RoundedCornerShape(2.dp)),
            color = DesignColors.Accent,
            trackColor = DesignColors.Divider,
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    }
}
