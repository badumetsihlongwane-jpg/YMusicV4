package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ymusic.ui.playhistory.PlayAgainSession
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.error_generic
import io.ymusic.ui.resources.play_again_resume
import io.ymusic.ui.resources.play_again_track_of
import io.ymusic.ui.resources.section_play_again
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SonoraHomeRecent(graph: AppGraph, coordinator: PlaybackCoordinator) {
    val store = graph.playHistory?.playAgain ?: return
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val genericError = stringResource(Res.string.error_generic)
    val log = remember(graph) { graph.logger?.fork("sonora-home") }
    var sessions by remember(store) { mutableStateOf<List<PlayAgainSession>?>(null) }

    LaunchedEffect(store, genericError) {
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

    val recent = sessions.orEmpty().take(8)
    if (recent.isEmpty()) return

    Column(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(Res.string.section_play_again),
            style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
            color = DesignColors.InkStrong,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recent, key = { it.queueId }) { session ->
                RecentListeningCard(session) {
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
}

@Composable
private fun RecentListeningCard(session: PlayAgainSession, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .width(148.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            ArtImage(session.thumbnailUrl, RoundedCornerShape(16.dp)) {
                ThumbPlaceholder(Icons.Outlined.MusicNote, 28.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .size(34.dp).clip(CircleShape).background(DesignColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.play_again_resume), tint = DesignColors.OnAccent)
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
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = DesignColors.Accent,
            trackColor = DesignColors.Divider,
        )
    }
}
